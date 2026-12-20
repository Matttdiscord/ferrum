package dev.ferrum.cubic;

import dev.ferrum.FerrumClient;
import dev.ferrum.nativebridge.NativeLoader;
import dev.ferrum.util.CpuTime;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.render.chunk.ChunkRendererRegion;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BlockModelPart;
import net.minecraft.client.render.model.BlockStateModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;

public final class CubicReplacement {
    private static final int SECTION_VOLUME = CubicVisibility.SECTION_VOLUME;
    private static final int GRID_DIM = CubicVisibility.GRID_DIM;
    private static final int GRID_VOLUME = CubicVisibility.GRID_VOLUME;
    private static final AtomicInteger ERROR_LOGS = new AtomicInteger();

    private static final ClassValue<Boolean> CUSTOM_SIDE_INVISIBILITY = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return overridesSideInvisibility(type);
        }
    };

    private static volatile boolean enabled = false;

    private static final LongAdder SECTIONS = new LongAdder();
    private static final LongAdder REPLACED_BLOCKS = new LongAdder();
    private static final LongAdder SKIPPED_BLOCKS = new LongAdder();
    private static final LongAdder VISIBLE_FACES = new LongAdder();
    private static final LongAdder CULLED_FACES = new LongAdder();
    private static final LongAdder FALLBACKS = new LongAdder();
    private static final LongAdder SETUP_COUNT = new LongAdder();
    private static final LongAdder SETUP_WALL = new LongAdder();
    private static final LongAdder SETUP_CPU = new LongAdder();

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);
    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();

    private CubicReplacement() {
    }

    @FunctionalInterface
    interface OpaqueLookup {
        boolean isOpaque(int x, int y, int z);
    }

    private static final class Scratch {
        final ByteBuffer occupancy = ByteBuffer.allocateDirect(GRID_VOLUME).order(ByteOrder.nativeOrder());
        final ByteBuffer masks = ByteBuffer.allocateDirect(SECTION_VOLUME).order(ByteOrder.nativeOrder());
        final BlockPos.Mutable cursor = new BlockPos.Mutable();
    }

    static final class Context {
        final Object region;
        final int originX;
        final int originY;
        final int originZ;
        final byte[] masks;
        final List<BlockModelPart> filteredParts = new ArrayList<>();
        final List<FilteredPart> partPool = new ArrayList<>();
        final MaskCull maskCull = new MaskCull();
        long replacedBlocks;
        long skippedBlocks;
        long visibleFaces;
        long culledFaces;

        Context(Object region, int originX, int originY, int originZ, byte[] masks) {
            this.region = region;
            this.originX = originX;
            this.originY = originY;
            this.originZ = originZ;
            this.masks = masks;
        }

        void countMask(int mask) {
            if (mask == 0) {
                skippedBlocks++;
                culledFaces += CubicVisibility.FACE_COUNT;
                return;
            }
            int visible = Integer.bitCount(mask & CubicVisibility.FACE_MASK);
            replacedBlocks++;
            visibleFaces += visible;
            culledFaces += CubicVisibility.FACE_COUNT - visible;
        }

        int maskAt(int worldX, int worldY, int worldZ) {
            int x = worldX - this.originX;
            int y = worldY - this.originY;
            int z = worldZ - this.originZ;
            if (x < 0 || x >= 16 || y < 0 || y >= 16 || z < 0 || z >= 16) {
                return -1;
            }
            return masks[CubicVisibility.cellIndex(x, y, z)] & CubicVisibility.FACE_MASK;
        }
    }

    static final class MaskCull implements Predicate<Direction> {
        int mask;

        void set(int mask) {
            this.mask = mask & CubicVisibility.FACE_MASK;
        }

        @Override
        public boolean test(Direction side) {
            return side != null && (mask & (1 << side.ordinal())) == 0;
        }
    }

    static final class FilteredPart implements BlockModelPart {
        private BlockModelPart delegate;
        private int mask;

        FilteredPart(BlockModelPart delegate, int mask) {
            reset(delegate, mask);
        }

        void reset(BlockModelPart delegate, int mask) {
            this.delegate = delegate;
            this.mask = mask & CubicVisibility.FACE_MASK;
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable Direction side) {
            if (side != null && (mask & (1 << side.ordinal())) == 0) {
                return List.of();
            }
            return delegate.getQuads(side);
        }

        @Override
        public boolean useAmbientOcclusion() {
            return delegate.useAmbientOcclusion();
        }

        @Override
        public Sprite particleSprite() {
            return delegate.particleSprite();
        }
    }

    static boolean overridesSideInvisibility(Class<?> blockClass) {
        Class<?> type = blockClass;
        while (type != null && type != AbstractBlock.class && type != Object.class) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals("isSideInvisible")
                        && method.getParameterCount() == 3
                        && method.getParameterTypes()[0] == BlockState.class
                        && method.getParameterTypes()[1] == BlockState.class
                        && method.getParameterTypes()[2] == Direction.class) {
                    return true;
                }
            }
            type = type.getSuperclass();
        }
        return false;
    }

    static boolean isSafeOpaqueCube(BlockState state) {
        return state != null && state.isOpaqueFullCube()
                && !CUSTOM_SIDE_INVISIBILITY.get(state.getBlock().getClass());
    }

    static int pooledPartCount(Context context) {
        return context.partPool.size();
    }

    static List<BlockModelPart> filterParts(Context context, List<BlockModelPart> parts, int mask) {
        List<BlockModelPart> filtered = context.filteredParts;
        filtered.clear();
        int size = parts.size();
        for (int i = 0; i < size; i++) {
            FilteredPart wrapper;
            if (i < context.partPool.size()) {
                wrapper = context.partPool.get(i);
                wrapper.reset(parts.get(i), mask);
            } else {
                wrapper = new FilteredPart(parts.get(i), mask);
                context.partPool.add(wrapper);
            }
            filtered.add(wrapper);
        }
        return filtered;
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (!value) {
            CURRENT.remove();
        }
    }

    public static Context beginSection(ChunkRendererRegion region, ChunkSectionPos sectionPos) {
        CURRENT.remove();
        if (!enabled || !NativeLoader.isLoaded()) {
            return null;
        }
        int originX = sectionPos.getMinX();
        int originY = sectionPos.getMinY();
        int originZ = sectionPos.getMinZ();
        Scratch scratch = SCRATCH.get();
        try {
            Context context = prepareContext(region, originX, originY, originZ,
                    (x, y, z) -> region.getBlockState(scratch.cursor.set(x, y, z))
                            .isOpaqueFullCube());
            if (context == null) {
                FALLBACKS.increment();
            }
            return context;
        } catch (Throwable t) {
            CURRENT.remove();
            FALLBACKS.increment();
            logError(t);
            return null;
        }
    }

    static Context prepareContext(Object region, int originX, int originY, int originZ,
                                  OpaqueLookup lookup) {
        long startWall = System.nanoTime();
        long startCpu = CpuTime.now();
        byte[] masks = computeMasks(originX, originY, originZ, lookup);
        if (masks == null) {
            return null;
        }
        long wall = System.nanoTime() - startWall;
        long cpu = startCpu >= 0 ? CpuTime.now() - startCpu : -1L;
        SETUP_COUNT.increment();
        SETUP_WALL.add(wall);
        if (cpu >= 0) {
            SETUP_CPU.add(cpu);
        }
        Context context = new Context(region, originX, originY, originZ, masks);
        CURRENT.set(context);
        return context;
    }

    static byte[] computeMasks(int originX, int originY, int originZ, OpaqueLookup lookup) {
        Scratch scratch = SCRATCH.get();
        ByteBuffer occupancy = scratch.occupancy;
        int i = 0;
        for (int gy = 0; gy < GRID_DIM; gy++) {
            int wy = originY + gy - 1;
            for (int gz = 0; gz < GRID_DIM; gz++) {
                int wz = originZ + gz - 1;
                for (int gx = 0; gx < GRID_DIM; gx++) {
                    occupancy.put(i++, lookup.isOpaque(originX + gx - 1, wy, wz) ? (byte) 1 : (byte) 0);
                }
            }
        }
        int opaque = CubicVisibility.nativeFaceMask(occupancy, scratch.masks);
        if (opaque < 0) {
            logError("kernel failed with code " + opaque);
            return null;
        }
        byte[] result = new byte[SECTION_VOLUME];
        scratch.masks.get(0, result, 0, SECTION_VOLUME);
        return result;
    }

    public static void endSection() {
        Context context = CURRENT.get();
        CURRENT.remove();
        if (context == null) {
            return;
        }
        SECTIONS.increment();
        REPLACED_BLOCKS.add(context.replacedBlocks);
        SKIPPED_BLOCKS.add(context.skippedBlocks);
        VISIBLE_FACES.add(context.visibleFaces);
        CULLED_FACES.add(context.culledFaces);
    }

    static Context currentContext() {
        return CURRENT.get();
    }

    public static void renderBlock(BlockRenderManager manager, BlockState state, BlockPos pos,
                                   BlockRenderView world, MatrixStack matrices,
                                   VertexConsumer vertexConsumer, boolean cull,
                                   List<BlockModelPart> parts) {
        if (!enabled || !cull || !isSafeOpaqueCube(state)) {
            manager.renderBlock(state, pos, world, matrices, vertexConsumer, cull, parts);
            return;
        }
        Context context = CURRENT.get();
        if (context == null || context.region != world) {
            manager.renderBlock(state, pos, world, matrices, vertexConsumer, cull, parts);
            return;
        }
        int mask = context.maskAt(pos.getX(), pos.getY(), pos.getZ());
        if (mask < 0) {
            manager.renderBlock(state, pos, world, matrices, vertexConsumer, cull, parts);
            return;
        }
        context.countMask(mask);
        if (mask == 0) {
            return;
        }

        List<BlockModelPart> filtered = filterParts(context, parts, mask);
        manager.renderBlock(state, pos, world, matrices, vertexConsumer, false, filtered);
    }

    public static boolean renderIndigo(BlockStateModel model, QuadEmitter emitter,
                                       BlockRenderView view, BlockPos pos, BlockState state,
                                       Random random, Predicate<Direction> cullTest) {
        if (!enabled || !isSafeOpaqueCube(state)) {
            return false;
        }
        Context context = CURRENT.get();
        if (context == null || context.region != view) {
            return false;
        }
        int mask = context.maskAt(pos.getX(), pos.getY(), pos.getZ());
        if (mask < 0) {
            return false;
        }
        context.countMask(mask);
        if (mask == 0) {
            return true;
        }
        context.maskCull.set(mask);
        model.emitQuads(emitter, view, pos, state, random, context.maskCull);
        return true;
    }

    private static void logError(Throwable t) {
        if (ERROR_LOGS.getAndIncrement() < 3) {
            FerrumClient.LOGGER.warn("[Ferrum] Cubic replacement setup failed; using vanilla for this section", t);
        }
    }

    private static void logError(String message) {
        if (ERROR_LOGS.getAndIncrement() < 3) {
            FerrumClient.LOGGER.warn("[Ferrum] Cubic replacement fallback: {}", message);
        }
    }

    public static Snapshot snapshot() {
        return new Snapshot(enabled, NativeLoader.isLoaded(), SECTIONS.sum(), REPLACED_BLOCKS.sum(),
                SKIPPED_BLOCKS.sum(), VISIBLE_FACES.sum(), CULLED_FACES.sum(), FALLBACKS.sum(),
                SETUP_COUNT.sum(), SETUP_WALL.sum(), SETUP_CPU.sum());
    }

    public static void resetStats() {
        SECTIONS.reset();
        REPLACED_BLOCKS.reset();
        SKIPPED_BLOCKS.reset();
        VISIBLE_FACES.reset();
        CULLED_FACES.reset();
        FALLBACKS.reset();
        SETUP_COUNT.reset();
        SETUP_WALL.reset();
        SETUP_CPU.reset();
    }

    public record Snapshot(boolean enabled, boolean nativeAvailable, long sections,
                           long replacedBlocks, long skippedBlocks, long visibleFaces,
                           long culledFaces, long fallbacks,
                           long setupCount, long setupWall, long setupCpu) {

        public double culledFaceRatio() {
            long total = visibleFaces + culledFaces;
            return total == 0 ? 0.0 : (double) culledFaces / total;
        }

        public double setupWallMs() {
            return setupCount == 0 ? 0.0 : setupWall / 1e6 / setupCount;
        }

        public double setupCpuMs() {
            return setupCount == 0 ? 0.0 : setupCpu / 1e6 / setupCount;
        }
    }
}

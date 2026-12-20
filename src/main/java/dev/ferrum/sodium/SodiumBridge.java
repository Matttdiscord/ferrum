package dev.ferrum.sodium;

import dev.ferrum.FerrumClient;
import dev.ferrum.mixin.sodium.ArrayLightDataCacheAccessor;
import dev.ferrum.nativebridge.FerrumNative;
import dev.ferrum.util.CpuTime;
import net.caffeinemc.mods.sodium.client.model.light.data.ArrayLightDataCache;
import net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess;
import net.caffeinemc.mods.sodium.client.model.light.data.QuadLightData;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.quad.TQuad;
import net.caffeinemc.mods.sodium.client.util.color.BoxBlur;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeEffects;
import net.minecraft.world.biome.ColorResolver;
import org.joml.Vector3fc;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

public final class SodiumBridge {
    private static final int BIOME_CELLS = 12 * 12 * 12;
    private static final int BIAS_SHORTS = BIOME_CELLS * 3;
    private static final int MAX_SIZE_XZ = 16 + (2 + 32) * 2;
    private static final int SORT_RADIX_THRESHOLD = 80;
    private static final int LIGHT_SAMPLES = 10;
    private static final int LIGHT_OUTPUT_BYTES = 16;
    private static final int LIGHT_SAMPLE_MASK = 63;
    private static final int LIGHT_BLOCK_SIZE = 1024;
    private static final int LIGHT_OP_BIT = 1 << 29;
    private static final int LIGHT_FO_BIT = 1 << 30;

    private static final Direction[][] LIGHT_FACES = {
            {Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH},
            {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH},
            {Direction.UP, Direction.DOWN, Direction.EAST, Direction.WEST},
            {Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP},
            {Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH},
            {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH},
    };

    private static final int[][] LIGHT_DELTAS = new int[6][8];

    private static final int[][] LIGHT_OFFSETS = new int[6][24];

    private static final int[] LIGHT_FACE_DELTA = new int[6];

    static {
        int[][] cornerPairs = {{0, 2}, {0, 3}, {1, 2}, {1, 3}};
        for (Direction dir : Direction.values()) {
            int ord = dir.ordinal();
            Direction[] faces = LIGHT_FACES[ord];
            int[] deltas = LIGHT_DELTAS[ord];
            int[] offsets = LIGHT_OFFSETS[ord];

            for (int i = 0; i < 4; i++) {
                int dx = faces[i].getOffsetX();
                int dy = faces[i].getOffsetY();
                int dz = faces[i].getOffsetZ();
                offsets[i * 3] = dx;
                offsets[i * 3 + 1] = dy;
                offsets[i * 3 + 2] = dz;
                deltas[i] = dz * 400 + dy * 20 + dx;
            }
            for (int k = 0; k < 4; k++) {
                int a = cornerPairs[k][0];
                int b = cornerPairs[k][1];
                int dx = faces[a].getOffsetX() + faces[b].getOffsetX();
                int dy = faces[a].getOffsetY() + faces[b].getOffsetY();
                int dz = faces[a].getOffsetZ() + faces[b].getOffsetZ();
                int slot = (4 + k) * 3;
                offsets[slot] = dx;
                offsets[slot + 1] = dy;
                offsets[slot + 2] = dz;
                deltas[4 + k] = dz * 400 + dy * 20 + dx;
            }
            LIGHT_FACE_DELTA[ord] = dir.getOffsetZ() * 400 + dir.getOffsetY() * 20 + dir.getOffsetX();
        }
    }

    private static final AtomicInteger COLOR_ERROR_LOGS = new AtomicInteger();
    private static final AtomicInteger SORT_ERROR_LOGS = new AtomicInteger();
    private static final AtomicInteger LIGHT_ERROR_LOGS = new AtomicInteger();
    private static final AtomicInteger MISMATCH_LOGS = new AtomicInteger();

    private static final ThreadLocal<ThreadState> STATE = ThreadLocal.withInitial(ThreadState::new);

    private SodiumBridge() {
    }

    public static ThreadState threadState() {
        return STATE.get();
    }

    public static final class ThreadState {
        final ByteBuffer biomesBuf = direct(BIOME_CELLS * 2);
        final ShortBuffer biomesView = biomesBuf.asShortBuffer();
        final ByteBuffer biasBuf = direct(BIAS_SHORTS * 2);
        final ShortBuffer biasView = biasBuf.asShortBuffer();
        final ByteBuffer uniformBuf = direct(BIOME_CELLS);
        final ByteBuffer paletteBuf = direct(BIOME_CELLS * 4);
        final IntBuffer paletteView = paletteBuf.asIntBuffer();
        final ByteBuffer colorOutBuf = direct(MAX_SIZE_XZ * MAX_SIZE_XZ * 4);
        final IntBuffer colorOutView = colorOutBuf.asIntBuffer();

        final int[] lightSamples = new int[LIGHT_SAMPLES];
        final ByteBuffer lightOutBuf = direct(LIGHT_OUTPUT_BYTES);
        final FloatBuffer lightAoView = lightOutBuf.asFloatBuffer();

        Biome[] palette = new Biome[64];
        int paletteSize;
        Object snapshotOwner;
        long snapshotStamp;
        boolean hasSnapshot;

        ColorResolver cachedResolver;

        int sortCapacity;
        ByteBuffer centroidBuf;
        FloatBuffer centroidView;
        ByteBuffer permBuf;
        IntBuffer permView;
        int[] indexScratch = new int[0];
        Vector3fc[] cachedCentroids;
        TQuad[] cachedQuads;
        int cachedCentroidCount;

        long timerStartWall = -1L;
        long timerStartCpu = -1L;
        int verifyIndexBase;
        boolean lightVerifyPending;
        boolean lightJavaPending;
        boolean lightJavaTimed;
        int lightNativeSampleCounter;
        int lightNativePendingCount;
        int lightJavaSampleCounter;
        int lightJavaPendingCount;
        long lightJavaSampleStartWall;

        private static ByteBuffer direct(int bytes) {
            return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        }
    }

    public static boolean ensureColorSnapshot(Object owner, long stamp,
                                              RegistryEntry<Biome>[] biomes, boolean[] uniform,
                                              short[] biasData,
                                              int blockX, int blockY, int blockZ,
                                              int minX, int minY, int minZ,
                                              int maxX, int maxY, int maxZ,
                                              int blendRadius) {
        ThreadState state = STATE.get();
        if (state.hasSnapshot && state.snapshotOwner == owner && state.snapshotStamp == stamp) {
            return true;
        }
        state.hasSnapshot = false;
        state.cachedResolver = null;

        if (biomes == null || uniform == null || biasData == null
                || biomes.length < BIOME_CELLS || uniform.length < BIOME_CELLS
                || biasData.length < BIAS_SHORTS) {
            SodiumStats.recordColorFallback();
            return false;
        }

        int count = 0;
        for (int i = 0; i < BIOME_CELLS; i++) {
            RegistryEntry<Biome> entry = biomes[i];
            if (entry == null) {
                SodiumStats.recordColorFallback();
                return false;
            }
            Biome biome = entry.value();
            int id = -1;
            for (int p = 0; p < count; p++) {
                if (state.palette[p] == biome) {
                    id = p;
                    break;
                }
            }
            if (id < 0) {
                if (count == state.palette.length) {
                    state.palette = Arrays.copyOf(state.palette, count * 2);
                }
                state.palette[count] = biome;
                id = count++;
            }
            state.biomesView.put(i, (short) id);
        }
        state.paletteSize = count;

        for (int i = 0; i < BIOME_CELLS; i++) {
            state.uniformBuf.put(i, uniform[i] ? (byte) 1 : (byte) 0);
        }
        for (int i = 0; i < BIAS_SHORTS; i++) {
            state.biasView.put(i, biasData[i]);
        }

        int result = FerrumNative.biomeSnapshot(
                state.biomesBuf, state.biasBuf, state.uniformBuf,
                blockX, blockY, blockZ,
                minX, minY, minZ, maxX, maxY, maxZ,
                blendRadius);
        if (result != 0) {
            SodiumStats.recordColorFallback();
            logColorError("snapshot failed with code " + result);
            return false;
        }

        state.snapshotOwner = owner;
        state.snapshotStamp = stamp;
        state.hasSnapshot = true;
        return true;
    }

    public static boolean tryFillColor(int relY, ColorResolver resolver, int[] out) {
        ThreadState state = STATE.get();
        if (!state.hasSnapshot || state.paletteSize == 0) {
            return false;
        }
        if (state.cachedResolver != resolver) {
            if (!preparePalette(state, resolver)) {
                return false;
            }
            state.cachedResolver = resolver;
        }

        long startWall = System.nanoTime();
        long startCpu = CpuTime.now();
        int cells = FerrumNative.biomeFillSlice(relY, state.paletteBuf, state.colorOutBuf);
        if (cells != out.length) {
            SodiumStats.recordColorFallback();
            logColorError("fill failed: code " + cells + ", expected " + out.length + " cells");
            return false;
        }
        state.colorOutView.position(0);
        state.colorOutView.get(out, 0, cells);
        long wall = System.nanoTime() - startWall;
        long cpu = startCpu >= 0 ? CpuTime.now() - startCpu : -1L;
        SodiumStats.recordColorNative(wall, cpu);
        return true;
    }

    public static boolean verifyColor(int relY, ColorResolver resolver, int[] out,
                                      long javaWall, long javaCpu) {
        ThreadState state = STATE.get();
        if (!state.hasSnapshot || state.paletteSize == 0) {
            return false;
        }
        if (!preparePalette(state, resolver)) {
            return false;
        }
        state.cachedResolver = null;
        long startWall = System.nanoTime();
        long startCpu = CpuTime.now();
        int cells = FerrumNative.biomeFillSlice(relY, state.paletteBuf, state.colorOutBuf);
        if (cells != out.length) {
            SodiumStats.recordColorFallback();
            logColorError("verify fill failed: code " + cells + ", expected " + out.length + " cells");
            return false;
        }
        long wall = System.nanoTime() - startWall;
        long cpu = startCpu >= 0 ? CpuTime.now() - startCpu : -1L;
        state.colorOutView.position(0);
        boolean mismatch = false;
        int badIndex = -1;
        int actual = 0;
        int expected = 0;
        for (int i = 0; i < cells; i++) {
            actual = state.colorOutView.get();
            expected = out[i];
            if (actual != expected) {
                mismatch = true;
                badIndex = i;
                break;
            }
        }
        SodiumStats.recordColorVerify(wall, cpu, javaWall, javaCpu, mismatch);
        if (mismatch) {
            logMismatch("color slice relY=" + relY + " resolver=" + resolver
                    + " cell=" + badIndex + " java=0x" + Integer.toHexString(expected)
                    + " rust=0x" + Integer.toHexString(actual));
        }
        return true;
    }

    private static boolean preparePalette(ThreadState state, ColorResolver resolver) {
        boolean supported = resolver == BiomeColors.GRASS_COLOR
                || resolver == BiomeColors.FOLIAGE_COLOR
                || resolver == BiomeColors.DRY_FOLIAGE_COLOR
                || resolver == BiomeColors.WATER_COLOR;
        if (!supported) {
            SodiumStats.recordColorSkipped();
            return false;
        }
        int paletteSize = state.paletteSize;
        for (int i = 0; i < paletteSize; i++) {
            Biome biome = state.palette[i];
            if (resolver == BiomeColors.GRASS_COLOR
                    && biome.getEffects().grassColorModifier() == BiomeEffects.GrassColorModifier.SWAMP) {
                SodiumStats.recordColorSkipped();
                return false;
            }
        }
        for (int i = 0; i < paletteSize; i++) {
            state.paletteView.put(i, resolver.getColor(state.palette[i], 0.0, 0.0));
        }
        return true;
    }

    public static boolean trySort(IntBuffer indexBuffer, Vector3fc[] centroids,
                                  TQuad[] quads, Vector3fc cameraPos) {
        int count = centroidCount(centroids, quads);
        if (count <= SORT_RADIX_THRESHOLD) {
            return false;
        }
        ThreadState state = STATE.get();
        ensureSortCapacity(state, count);

        long startWall = System.nanoTime();
        long startCpu = CpuTime.now();
        fillCentroids(state, centroids, quads, count);
        int result = FerrumNative.translucentSort(state.centroidBuf, count,
                cameraPos.x(), cameraPos.y(), cameraPos.z(), state.permBuf);
        if (result != count) {
            SodiumStats.recordSortFallback();
            logSortError("kernel failed: code " + result + ", expected " + count);
            return false;
        }
        int[] pattern = state.indexScratch;
        IntBuffer perm = state.permView;
        for (int i = 0, out = 0; i < count; i++) {
            int vertexBase = perm.get(i) * 4;
            pattern[out++] = vertexBase;
            pattern[out++] = vertexBase + 1;
            pattern[out++] = vertexBase + 2;
            pattern[out++] = vertexBase + 2;
            pattern[out++] = vertexBase + 3;
            pattern[out++] = vertexBase;
        }
        indexBuffer.put(pattern, 0, count * 6);
        long wall = System.nanoTime() - startWall;
        long cpu = startCpu >= 0 ? CpuTime.now() - startCpu : -1L;
        SodiumStats.recordSortNative(wall, cpu, count);
        return true;
    }

    public static boolean verifySort(IntBuffer indexBuffer, Vector3fc[] centroids,
                                     TQuad[] quads, Vector3fc cameraPos,
                                     long javaWall, long javaCpu) {
        int count = centroidCount(centroids, quads);
        if (count <= SORT_RADIX_THRESHOLD) {
            return false;
        }
        ThreadState state = STATE.get();
        ensureSortCapacity(state, count);

        long startWall = System.nanoTime();
        long startCpu = CpuTime.now();
        fillCentroids(state, centroids, quads, count);
        int result = FerrumNative.translucentSort(state.centroidBuf, count,
                cameraPos.x(), cameraPos.y(), cameraPos.z(), state.permBuf);
        if (result != count) {
            SodiumStats.recordSortFallback();
            logSortError("verify kernel failed: code " + result + ", expected " + count);
            return false;
        }
        long wall = System.nanoTime() - startWall;
        long cpu = startCpu >= 0 ? CpuTime.now() - startCpu : -1L;

        int base = state.verifyIndexBase;
        boolean mismatch = false;
        int badPosition = -1;
        int expected = 0;
        int actual = 0;
        int position = 0;
        for (int i = 0; i < count && !mismatch; i++) {
            int quad = state.permView.get(i);
            int vertexBase = quad * 4;
            int[] pattern = {vertexBase, vertexBase + 1, vertexBase + 2,
                    vertexBase + 2, vertexBase + 3, vertexBase};
            for (int p = 0; p < 6; p++) {
                expected = indexBuffer.get(base + position);
                actual = pattern[p];
                if (expected != actual) {
                    mismatch = true;
                    badPosition = position;
                    break;
                }
                position++;
            }
        }
        SodiumStats.recordSortVerify(wall, cpu, javaWall, javaCpu, count, mismatch);
        if (mismatch) {
            logMismatch("sort quads=" + count + " index=" + badPosition
                    + " java=" + expected + " rust=" + actual);
        }
        return true;
    }

    private static int centroidCount(Vector3fc[] centroids, TQuad[] quads) {
        if (centroids != null) {
            return centroids.length;
        }
        return quads != null ? quads.length : 0;
    }

    private static void fillCentroids(ThreadState state, Vector3fc[] centroids,
                                      TQuad[] quads, int count) {
        if (centroids != null) {
            if (state.cachedCentroids == centroids && state.cachedCentroidCount == count) {
                return;
            }
        } else if (state.cachedCentroids == null && state.cachedQuads == quads
                && state.cachedCentroidCount == count) {
            return;
        }
        FloatBuffer view = state.centroidView;
        for (int i = 0; i < count; i++) {
            Vector3fc center = centroids != null ? centroids[i] : quads[i].getCenter();
            int base = i * 3;
            view.put(base, center.x());
            view.put(base + 1, center.y());
            view.put(base + 2, center.z());
        }
        state.cachedCentroids = centroids;
        state.cachedQuads = centroids == null ? quads : null;
        state.cachedCentroidCount = count;
    }

    private static void ensureSortCapacity(ThreadState state, int count) {
        if (count <= state.sortCapacity) {
            return;
        }
        int capacity = Math.max(count, Math.max(256, state.sortCapacity * 2));
        state.centroidBuf = ThreadState.direct(capacity * 12);
        state.centroidView = state.centroidBuf.asFloatBuffer();
        state.permBuf = ThreadState.direct(capacity * 4);
        state.permView = state.permBuf.asIntBuffer();
        state.indexScratch = new int[capacity * 6];
        state.sortCapacity = capacity;
        state.cachedCentroids = null;
        state.cachedQuads = null;
        state.cachedCentroidCount = 0;
    }

    private static void gatherLightSamples(LightDataAccess cache, BlockPos pos, Direction dir,
                                           int[] samples) {
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        int bx = x + dir.getOffsetX();
        int by = y + dir.getOffsetY();
        int bz = z + dir.getOffsetZ();

        if (cache instanceof ArrayLightDataCache arrayCache) {
            ArrayLightDataCacheAccessor access = null;
            if (arrayCache instanceof ArrayLightDataCacheAccessor cast) {
                access = cast;
            }
            if (access != null) {
                int[] light = access.ferrum$light();
                int xo = access.ferrum$xOffset();
                int yo = access.ferrum$yOffset();
                int zo = access.ferrum$zOffset();
                computeLightSamplesFromArray(light, xo, yo, zo, arrayCache, x, y, z, dir, samples);
                return;
            }
        }

        int centerBase = cache.get(bx, by, bz);
        int centerPos = (centerBase & LIGHT_FO_BIT) != 0 ? cache.get(x, y, z) : 0;

        Direction[] faces = LIGHT_FACES[dir.ordinal()];
        int s0 = cache.get(bx, by, bz, faces[0]);
        int s1 = cache.get(bx, by, bz, faces[1]);
        int s2 = cache.get(bx, by, bz, faces[2]);
        int s3 = cache.get(bx, by, bz, faces[3]);

        int c02 = ((s2 & LIGHT_OP_BIT) != 0 && (s0 & LIGHT_OP_BIT) != 0)
                ? 0 : cache.get(bx, by, bz, faces[0], faces[2]);
        int c03 = ((s3 & LIGHT_OP_BIT) != 0 && (s0 & LIGHT_OP_BIT) != 0)
                ? 0 : cache.get(bx, by, bz, faces[0], faces[3]);
        int c12 = ((s2 & LIGHT_OP_BIT) != 0 && (s1 & LIGHT_OP_BIT) != 0)
                ? 0 : cache.get(bx, by, bz, faces[1], faces[2]);
        int c13 = ((s3 & LIGHT_OP_BIT) != 0 && (s1 & LIGHT_OP_BIT) != 0)
                ? 0 : cache.get(bx, by, bz, faces[1], faces[3]);

        samples[0] = centerBase;
        samples[1] = centerPos;
        samples[2] = s0;
        samples[3] = s1;
        samples[4] = s2;
        samples[5] = s3;
        samples[6] = c02;
        samples[7] = c03;
        samples[8] = c12;
        samples[9] = c13;
    }

    static void computeLightSamplesFromArray(int[] light, int xOffset, int yOffset, int zOffset,
                                             ArrayLightDataCache cache, int x, int y, int z,
                                             Direction dir, int[] samples) {
        int bx = x + dir.getOffsetX();
        int by = y + dir.getOffsetY();
        int bz = z + dir.getOffsetZ();
        int dirOrd = dir.ordinal();
        int base = ((bz - zOffset) * 20 + (by - yOffset)) * 20 + (bx - xOffset);
        int[] deltas = LIGHT_DELTAS[dirOrd];
        int[] offsets = LIGHT_OFFSETS[dirOrd];

        int centerBase = fastLightAt(cache, light, base, bx, by, bz);
        int centerPos = (centerBase & LIGHT_FO_BIT) != 0
                ? fastLightAt(cache, light, base - LIGHT_FACE_DELTA[dirOrd], x, y, z) : 0;

        int s0 = fastLightAt(cache, light, base + deltas[0],
                bx + offsets[0], by + offsets[1], bz + offsets[2]);
        int s1 = fastLightAt(cache, light, base + deltas[1],
                bx + offsets[3], by + offsets[4], bz + offsets[5]);
        int s2 = fastLightAt(cache, light, base + deltas[2],
                bx + offsets[6], by + offsets[7], bz + offsets[8]);
        int s3 = fastLightAt(cache, light, base + deltas[3],
                bx + offsets[9], by + offsets[10], bz + offsets[11]);

        int c02 = ((s2 & LIGHT_OP_BIT) != 0 && (s0 & LIGHT_OP_BIT) != 0) ? 0
                : fastLightAt(cache, light, base + deltas[4],
                        bx + offsets[12], by + offsets[13], bz + offsets[14]);
        int c03 = ((s3 & LIGHT_OP_BIT) != 0 && (s0 & LIGHT_OP_BIT) != 0) ? 0
                : fastLightAt(cache, light, base + deltas[5],
                        bx + offsets[15], by + offsets[16], bz + offsets[17]);
        int c12 = ((s2 & LIGHT_OP_BIT) != 0 && (s1 & LIGHT_OP_BIT) != 0) ? 0
                : fastLightAt(cache, light, base + deltas[6],
                        bx + offsets[18], by + offsets[19], bz + offsets[20]);
        int c13 = ((s3 & LIGHT_OP_BIT) != 0 && (s1 & LIGHT_OP_BIT) != 0) ? 0
                : fastLightAt(cache, light, base + deltas[7],
                        bx + offsets[21], by + offsets[22], bz + offsets[23]);

        samples[0] = centerBase;
        samples[1] = centerPos;
        samples[2] = s0;
        samples[3] = s1;
        samples[4] = s2;
        samples[5] = s3;
        samples[6] = c02;
        samples[7] = c03;
        samples[8] = c12;
        samples[9] = c13;
    }

    private static int fastLightAt(ArrayLightDataCache cache, int[] light,
                                   int index, int x, int y, int z) {
        int value = light[index];
        return value != 0 ? value : cache.get(x, y, z);
    }

    public static boolean tryLight(ThreadState state, LightDataAccess cache, BlockPos pos, Direction dir,
                                   boolean shade, QuadLightData out) {
        int dirOrd = dir.ordinal();
        int[] samples = state.lightSamples;
        boolean sampled = (++state.lightNativeSampleCounter & LIGHT_SAMPLE_MASK) == 0;
        long startWall = sampled ? System.nanoTime() : 0L;
        state.lightNativePendingCount++;
        long packedLm;
        try {
            gatherLightSamples(cache, pos, dir, samples);
            float multiplier = cache.getLevel().getBrightness(dir, shade);
            packedLm = FerrumNative.smoothLightFace(samples[0], samples[1], samples[2], samples[3],
                    samples[4], samples[5], samples[6], samples[7], samples[8], samples[9], dirOrd,
                    multiplier, state.lightOutBuf);
        } catch (Throwable t) {
            state.lightNativePendingCount--;
            throw t;
        }
        if (isLightError(packedLm)) {
            state.lightNativePendingCount--;
            SodiumStats.recordLightFallback();
            logLightError("kernel failed: code " + packedLm);
            return false;
        }
        for (int i = 0; i < 4; i++) {
            out.lm[i] = unpackLightmap(packedLm, i);
            out.br[i] = state.lightAoView.get(i);
        }
        if (sampled) {
            long wall = System.nanoTime() - startWall;
            int faces = state.lightNativePendingCount;
            state.lightNativePendingCount = 0;
            SodiumStats.recordLightNative(wall, faces);
        }
        return true;
    }

    static boolean isLightError(long packed) {
        return (packed & 0x3L) != 0L;
    }

    static int unpackLightmap(long packed, int i) {
        int lane = (int) ((packed >>> (i << 4)) & 0xFFFFL);
        return (lane & 0xFF) | ((lane & 0xFF00) << 8);
    }

    public static void clearLightFacePending(ThreadState state) {
        if (state.lightJavaPending) {
            state.lightJavaPendingCount = 0;
            state.lightJavaSampleCounter = 0;
            state.lightJavaTimed = false;
        }
        state.lightVerifyPending = false;
        state.lightJavaPending = false;
    }

    public static void resetLightBatch(ThreadState state) {
        state.lightNativePendingCount = 0;
    }

    public static void onLightJavaHead() {
        onLightJavaHead(STATE.get());
    }

    public static void onLightJavaHead(ThreadState state) {
        state.lightJavaPending = true;
        state.lightJavaPendingCount++;
        if ((++state.lightJavaSampleCounter & LIGHT_SAMPLE_MASK) == 0) {
            state.lightJavaTimed = true;
            state.lightJavaSampleStartWall = System.nanoTime();
        } else {
            state.lightJavaTimed = false;
        }
    }

    public static long onLightJavaReturn() {
        return onLightJavaReturn(STATE.get());
    }

    public static long onLightJavaReturn(ThreadState state) {
        if (!state.lightJavaPending) {
            return -1L;
        }
        state.lightJavaPending = false;
        if (state.lightJavaTimed) {
            long wall = System.nanoTime() - state.lightJavaSampleStartWall;
            state.lightJavaTimed = false;
            int faces = state.lightJavaPendingCount;
            state.lightJavaPendingCount = 0;
            SodiumStats.recordLightJava(wall, faces);
            return wall;
        }
        return -1L;
    }

    public static void markLightVerify() {
        markLightVerify(STATE.get());
    }

    public static void markLightVerify(ThreadState state) {
        state.lightVerifyPending = true;
    }

    public static void verifyLight(LightDataAccess cache, BlockPos pos, Direction dir,
                                   boolean shade, QuadLightData out) {
        verifyLight(cache, pos, dir, shade, out, -1L);
    }

    public static void verifyLight(LightDataAccess cache, BlockPos pos, Direction dir,
                                   boolean shade, QuadLightData out, long javaWall) {
        ThreadState state = STATE.get();
        if (!state.lightVerifyPending) {
            return;
        }
        state.lightVerifyPending = false;
        int[] samples = state.lightSamples;
        long nativeStartWall = javaWall >= 0 ? System.nanoTime() : 0L;
        gatherLightSamples(cache, pos, dir, samples);
        float multiplier = cache.getLevel().getBrightness(dir, shade);
        long packedLm = FerrumNative.smoothLightFace(samples[0], samples[1], samples[2], samples[3],
                samples[4], samples[5], samples[6], samples[7], samples[8], samples[9], dir.ordinal(),
                multiplier, state.lightOutBuf);
        long nativeWall = javaWall >= 0 ? System.nanoTime() - nativeStartWall : 0L;
        if (isLightError(packedLm)) {
            SodiumStats.recordLightFallback();
            logLightError("verify kernel failed: code " + packedLm);
            return;
        }
        if (javaWall >= 0) {
            SodiumStats.recordLightVerifyPair(javaWall, nativeWall);
        }

        boolean mismatch = false;
        int badIndex = -1;
        int expectedLm = 0;
        int actualLm = 0;
        int expectedBr = 0;
        int actualBr = 0;
        for (int i = 0; i < 4; i++) {
            int al = unpackLightmap(packedLm, i);
            int el = out.lm[i];
            float ab = state.lightAoView.get(i);
            float eb = out.br[i];
            if (al != el || Float.floatToIntBits(ab) != Float.floatToIntBits(eb)) {
                mismatch = true;
                badIndex = i;
                expectedLm = el;
                actualLm = al;
                expectedBr = Float.floatToIntBits(eb);
                actualBr = Float.floatToIntBits(ab);
                break;
            }
        }
        SodiumStats.recordLightVerify(mismatch);
        if (mismatch) {
            logMismatch("light pos=" + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                    + " dir=" + dir + " vertex=" + badIndex
                    + " lm java=0x" + Integer.toHexString(expectedLm)
                    + " rust=0x" + Integer.toHexString(actualLm)
                    + " br java=0x" + Integer.toHexString(expectedBr)
                    + " rust=0x" + Integer.toHexString(actualBr));
        }
    }

    public static void beginVerifyTimer() {
        ThreadState state = STATE.get();
        state.timerStartWall = System.nanoTime();
        state.timerStartCpu = CpuTime.now();
    }

    public static void beginSortVerifyTimer(IntBuffer indexBuffer) {
        ThreadState state = STATE.get();
        state.timerStartWall = System.nanoTime();
        state.timerStartCpu = CpuTime.now();
        state.verifyIndexBase = indexBuffer.position();
    }

    public static long[] endVerifyTimer() {
        ThreadState state = STATE.get();
        if (state.timerStartWall < 0) {
            return null;
        }
        long wall = System.nanoTime() - state.timerStartWall;
        long cpu = state.timerStartCpu >= 0 ? CpuTime.now() - state.timerStartCpu : -1L;
        state.timerStartWall = -1L;
        state.timerStartCpu = -1L;
        return new long[]{wall, cpu};
    }

    private static void logColorError(String message) {
        if (COLOR_ERROR_LOGS.getAndIncrement() < 3) {
            FerrumClient.LOGGER.warn("[Ferrum] Sodium color fallback: {}", message);
        }
    }

    private static void logSortError(String message) {
        if (SORT_ERROR_LOGS.getAndIncrement() < 3) {
            FerrumClient.LOGGER.warn("[Ferrum] Sodium sort fallback: {}", message);
        }
    }

    private static void logLightError(String message) {
        if (LIGHT_ERROR_LOGS.getAndIncrement() < 3) {
            FerrumClient.LOGGER.warn("[Ferrum] Sodium light fallback: {}", message);
        }
    }

    private static void logMismatch(String message) {
        if (MISMATCH_LOGS.getAndIncrement() < 5) {
            FerrumClient.LOGGER.error("[Ferrum] Sodium verification mismatch: {}", message);
        }
    }
}

package dev.ferrum.cubic;

import dev.ferrum.nativebridge.FerrumNative;
import dev.ferrum.nativebridge.NativeLoader;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.TranslucentBlock;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BlockModelPart;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CubicReplacementTest {
    private static final int GRID_VOLUME = CubicVisibility.GRID_VOLUME;
    private static final int SECTION_VOLUME = CubicVisibility.SECTION_VOLUME;

    @BeforeAll
    static void loadNative() {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), NativeLoader.failure());
    }

    @BeforeEach
    void resetBefore() {
        CubicReplacement.setEnabled(false);
        CubicReplacement.endSection();
        CubicReplacement.resetStats();
    }

    @AfterEach
    void resetAfter() {
        CubicReplacement.setEnabled(false);
        CubicReplacement.endSection();
        CubicReplacement.resetStats();
    }

    private static byte[] occupied(int... grids) {
        byte[] occ = new byte[GRID_VOLUME];
        for (int i = 0; i < grids.length; i += 3) {
            occ[CubicVisibility.gridIndex(grids[i], grids[i + 1], grids[i + 2])] = 1;
        }
        return occ;
    }

    private static BlockModelPart part(List<BakedQuad> down, List<BakedQuad> east) {
        return new BlockModelPart() {
            @Override
            public List<BakedQuad> getQuads(Direction side) {
                if (side == Direction.DOWN) {
                    return down;
                }
                if (side == Direction.EAST) {
                    return east;
                }
                return List.of();
            }

            @Override
            public boolean useAmbientOcclusion() {
                return true;
            }

            @Override
            public Sprite particleSprite() {
                return null;
            }
        };
    }

    private static void assertNativeMatchesJava(byte[] occ) {
        byte[] javaOut = new byte[SECTION_VOLUME];
        int javaCount = CubicVisibility.javaFaceMask(occ, javaOut);

        ByteBuffer occBuf = ByteBuffer.allocateDirect(GRID_VOLUME).order(ByteOrder.nativeOrder());
        occBuf.put(0, occ, 0, GRID_VOLUME);
        ByteBuffer nativeBuf = ByteBuffer.allocateDirect(SECTION_VOLUME).order(ByteOrder.nativeOrder());
        int nativeCount = CubicVisibility.nativeFaceMask(occBuf, nativeBuf);
        byte[] nativeOut = new byte[SECTION_VOLUME];
        nativeBuf.get(0, nativeOut, 0, SECTION_VOLUME);

        assertEquals(javaCount, nativeCount, "opaque count");
        assertArrayEquals(javaOut, nativeOut, "face masks");
    }

    @Test
    void nativeMatchesJavaReferenceIncludingBordersAndRandomGrids() {
        byte[] empty = new byte[GRID_VOLUME];
        assertNativeMatchesJava(empty);
        byte[] out = new byte[SECTION_VOLUME];
        assertEquals(0, CubicVisibility.javaFaceMask(empty, out));
        for (byte b : out) {
            assertEquals(0, b);
        }

        byte[] single = occupied(6, 8, 10);
        assertNativeMatchesJava(single);
        assertEquals(1, CubicVisibility.javaFaceMask(single, out));
        assertEquals(0x3F, out[CubicVisibility.cellIndex(5, 7, 9)]);
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (!(x == 5 && y == 7 && z == 9)) {
                        assertEquals(0, out[CubicVisibility.cellIndex(x, y, z)], "non-opaque cell " + x + "," + y + "," + z);
                    }
                }
            }
        }

        byte[] full = new byte[GRID_VOLUME];
        for (int y = 1; y <= 16; y++) {
            for (int z = 1; z <= 16; z++) {
                for (int x = 1; x <= 16; x++) {
                    full[CubicVisibility.gridIndex(x, y, z)] = 1;
                }
            }
        }
        assertNativeMatchesJava(full);
        assertEquals(SECTION_VOLUME, CubicVisibility.javaFaceMask(full, out));
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int expected = 0;
                    if (y == 0) expected |= CubicVisibility.FACE_DOWN;
                    if (y == 15) expected |= CubicVisibility.FACE_UP;
                    if (z == 0) expected |= CubicVisibility.FACE_NORTH;
                    if (z == 15) expected |= CubicVisibility.FACE_SOUTH;
                    if (x == 0) expected |= CubicVisibility.FACE_WEST;
                    if (x == 15) expected |= CubicVisibility.FACE_EAST;
                    assertEquals(expected, out[CubicVisibility.cellIndex(x, y, z)] & 0xFF,
                            "boundary cell " + x + "," + y + "," + z);
                }
            }
        }

        byte[] pair = occupied(3 + 1, 4 + 1, 5 + 1, 4 + 1, 4 + 1, 5 + 1);
        assertNativeMatchesJava(pair);
        assertEquals(2, CubicVisibility.javaFaceMask(pair, out));
        assertEquals(0x3F & ~CubicVisibility.FACE_EAST, out[CubicVisibility.cellIndex(3, 4, 5)] & 0xFF);
        assertEquals(0x3F & ~CubicVisibility.FACE_WEST, out[CubicVisibility.cellIndex(4, 4, 5)] & 0xFF);

        byte[] border = occupied(1, 2, 3, 0, 2, 3);
        assertNativeMatchesJava(border);
        assertEquals(1, CubicVisibility.javaFaceMask(border, out));
        assertEquals(0, out[CubicVisibility.cellIndex(0, 1, 2)] & CubicVisibility.FACE_WEST);

        Random random = new Random(0x5EEDC0DEL);
        for (int i = 0; i < 12; i++) {
            byte[] randomOcc = new byte[GRID_VOLUME];
            for (int j = 0; j < GRID_VOLUME; j++) {
                randomOcc[j] = random.nextInt(100) < 35 ? (byte) 1 : 0;
            }
            assertNativeMatchesJava(randomOcc);
        }
    }

    @Test
    void jniErrorContractsForBadBuffers() {
        ByteBuffer occ = ByteBuffer.allocateDirect(GRID_VOLUME).order(ByteOrder.nativeOrder());
        ByteBuffer out = ByteBuffer.allocateDirect(SECTION_VOLUME).order(ByteOrder.nativeOrder());

        assertEquals(-1, FerrumNative.cubicFaceMask(ByteBuffer.allocate(GRID_VOLUME), out),
                "heap occupancy buffer");
        assertEquals(-2, FerrumNative.cubicFaceMask(occ, ByteBuffer.allocate(SECTION_VOLUME)),
                "heap output buffer");
        assertEquals(-3, FerrumNative.cubicFaceMask(
                ByteBuffer.allocateDirect(GRID_VOLUME - 1).order(ByteOrder.nativeOrder()), out),
                "short occupancy buffer");
        assertEquals(-3, FerrumNative.cubicFaceMask(occ,
                ByteBuffer.allocateDirect(SECTION_VOLUME - 1).order(ByteOrder.nativeOrder())),
                "short output buffer");
        assertEquals(0, FerrumNative.cubicFaceMask(occ, out), "valid empty buffers");
    }

    @Test
    void computeMasksExtractsSectionAndOneBlockBorder() {
        int originX = -48;
        int originY = 64;
        int originZ = 112;

        int targetX = originX + 5;
        int targetY = originY + 7;
        int targetZ = originZ + 9;
        int eastNeighborX = originX + 16;
        int eastLocalY = originY + 2;
        int eastLocalZ = originZ + 3;

        int[] calls = {0, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MIN_VALUE};
        byte[] masks = CubicReplacement.computeMasks(originX, originY, originZ, (x, y, z) -> {
            calls[0]++;
            calls[1] = Math.min(calls[1], x);
            calls[2] = Math.max(calls[2], x);
            calls[3] = Math.min(calls[3], y);
            calls[4] = Math.max(calls[4], y);
            calls[5] = Math.min(calls[5], z);
            calls[6] = Math.max(calls[6], z);
            return (x == targetX && y == targetY && z == targetZ)
                    || (x == originX + 15 && y == eastLocalY && z == eastLocalZ)
                    || (x == eastNeighborX && y == eastLocalY && z == eastLocalZ);
        });

        assertNotNull(masks);
        assertEquals(GRID_VOLUME, calls[0], "18^3 occupancy lookups");
        assertEquals(originX - 1, calls[1]);
        assertEquals(originX + 16, calls[2]);
        assertEquals(originY - 1, calls[3]);
        assertEquals(originY + 16, calls[4]);
        assertEquals(originZ - 1, calls[5]);
        assertEquals(originZ + 16, calls[6]);
        assertEquals(0x3F, masks[CubicVisibility.cellIndex(5, 7, 9)] & 0xFF);
        assertEquals(0x3F & ~CubicVisibility.FACE_EAST,
                masks[CubicVisibility.cellIndex(15, 2, 3)] & 0xFF,
                "opaque neighbour in the east border hides the section boundary face");
        assertEquals(0, masks[CubicVisibility.cellIndex(0, 0, 0)]);
    }

    @Test
    void filteredPartOnlyExposesNativeVisibleDirections() {
        List<BakedQuad> downQuads = List.of(new BakedQuad(null, null, null, null,
                0L, 0L, 0L, 0L, -1, Direction.DOWN, null, false, 0));
        List<BakedQuad> eastQuads = List.of(new BakedQuad(null, null, null, null,
                0L, 0L, 0L, 0L, -1, Direction.EAST, null, false, 0));
        List<BakedQuad> nullQuads = List.of(new BakedQuad(null, null, null, null,
                0L, 0L, 0L, 0L, -1, Direction.UP, null, false, 0));
        Map<Direction, List<BakedQuad>> bySide = new EnumMap<>(Direction.class);
        bySide.put(Direction.DOWN, downQuads);
        bySide.put(Direction.EAST, eastQuads);
        BlockModelPart delegate = new BlockModelPart() {
            @Override
            public List<BakedQuad> getQuads(Direction side) {
                return side == null ? nullQuads : bySide.getOrDefault(side, List.of());
            }

            @Override
            public boolean useAmbientOcclusion() {
                return true;
            }

            @Override
            public Sprite particleSprite() {
                return null;
            }
        };

        CubicReplacement.FilteredPart part = new CubicReplacement.FilteredPart(
                delegate, CubicVisibility.FACE_DOWN | CubicVisibility.FACE_EAST | 0x80);
        assertSame(downQuads, part.getQuads(Direction.DOWN));
        assertSame(eastQuads, part.getQuads(Direction.EAST));
        assertEquals(List.of(), part.getQuads(Direction.UP));
        assertEquals(List.of(), part.getQuads(Direction.NORTH));
        assertSame(nullQuads, part.getQuads(null), "unculled null-face quads pass through");
        assertTrue(part.useAmbientOcclusion());
        assertNull(part.particleSprite());

        CubicReplacement.FilteredPart empty = new CubicReplacement.FilteredPart(delegate, 0);
        for (Direction side : Direction.values()) {
            assertEquals(List.of(), empty.getQuads(side));
        }
        assertSame(nullQuads, empty.getQuads(null));
    }

    @Test
    void sectionCountersFlushAndResetThroughSnapshot() {
        Object region = new Object();
        int originX = 32;
        int originY = -16;
        int originZ = 0;
        CubicReplacement.Context context = CubicReplacement.prepareContext(
                region, originX, originY, originZ,
                (x, y, z) -> x == originX + 2 && y == originY + 3 && z == originZ + 4);
        assertNotNull(context);
        assertSame(context, CubicReplacement.currentContext());
        assertEquals(0x3F, context.maskAt(originX + 2, originY + 3, originZ + 4));
        assertEquals(0, context.maskAt(originX, originY, originZ));
        assertEquals(-1, context.maskAt(originX - 1, originY, originZ));
        assertEquals(-1, context.maskAt(originX + 16, originY, originZ));

        context.countMask(context.maskAt(originX + 2, originY + 3, originZ + 4));
        context.countMask(0);
        CubicReplacement.endSection();
        assertNull(CubicReplacement.currentContext());

        CubicReplacement.Snapshot snapshot = CubicReplacement.snapshot();
        assertFalse(snapshot.enabled());
        assertTrue(snapshot.nativeAvailable());
        assertEquals(1, snapshot.sections());
        assertEquals(1, snapshot.replacedBlocks());
        assertEquals(1, snapshot.skippedBlocks());
        assertEquals(6, snapshot.visibleFaces());
        assertEquals(6, snapshot.culledFaces());
        assertEquals(0, snapshot.fallbacks());
        assertEquals(0.5, snapshot.culledFaceRatio(), 1e-9);
        assertEquals(1, snapshot.setupCount());
        assertTrue(snapshot.setupWallMs() >= 0.0);
        assertTrue(snapshot.setupCpuMs() >= 0.0);

        CubicReplacement.resetStats();
        CubicReplacement.Snapshot cleared = CubicReplacement.snapshot();
        assertEquals(0, cleared.sections());
        assertEquals(0, cleared.replacedBlocks());
        assertEquals(0, cleared.skippedBlocks());
        assertEquals(0, cleared.visibleFaces());
        assertEquals(0, cleared.culledFaces());
        assertEquals(0, cleared.fallbacks());
        assertEquals(0.0, cleared.culledFaceRatio());
        assertEquals(0, cleared.setupCount());
        assertEquals(0.0, cleared.setupWallMs());
        assertEquals(0.0, cleared.setupCpuMs());

        CubicReplacement.setEnabled(true);
        assertTrue(CubicReplacement.enabled());
        assertTrue(CubicReplacement.snapshot().enabled());
        CubicReplacement.setEnabled(false);
        assertFalse(CubicReplacement.enabled());
        assertFalse(CubicReplacement.snapshot().enabled());
        assertNull(CubicReplacement.beginSection(null, null), "disabled path does not touch inputs");
    }

    @Test
    void blocksWithCustomSideVisibilityStayOnTheVanillaPath() {
        assertFalse(CubicReplacement.overridesSideInvisibility(Block.class));
        assertTrue(CubicReplacement.overridesSideInvisibility(TranslucentBlock.class));
        assertTrue(CubicReplacement.overridesSideInvisibility(LeavesBlock.class));
        assertFalse(CubicReplacement.overridesSideInvisibility(PlainBlock.class));
        assertTrue(CubicReplacement.overridesSideInvisibility(CustomSideVisibility.class));
        assertTrue(CubicReplacement.overridesSideInvisibility(InheritedCustomSideVisibility.class));
        assertFalse(CubicReplacement.isSafeOpaqueCube(null));
    }

    @Test
    void filteredPartWrappersArePooledAndResetPerBlock() {
        Object region = new Object();
        CubicReplacement.Context context = CubicReplacement.prepareContext(
                region, 0, 0, 0, (x, y, z) -> false);
        assertNotNull(context);
        List<BakedQuad> down = List.of(new BakedQuad(null, null, null, null,
                0L, 0L, 0L, 0L, -1, Direction.DOWN, null, false, 0));
        List<BakedQuad> east = List.of(new BakedQuad(null, null, null, null,
                0L, 0L, 0L, 0L, -1, Direction.EAST, null, false, 0));
        List<BlockModelPart> parts = List.of(part(down, east), part(down, east));

        List<BlockModelPart> first = CubicReplacement.filterParts(
                context, parts, CubicVisibility.FACE_DOWN);
        assertEquals(2, first.size());
        assertEquals(2, CubicReplacement.pooledPartCount(context));
        BlockModelPart firstWrapper = first.get(0);
        BlockModelPart secondWrapper = first.get(1);
        assertSame(down, firstWrapper.getQuads(Direction.DOWN));
        assertEquals(List.of(), firstWrapper.getQuads(Direction.EAST));

        List<BlockModelPart> second = CubicReplacement.filterParts(
                context, parts, CubicVisibility.FACE_EAST);
        assertSame(first, second, "filtered list is reused");
        assertSame(firstWrapper, second.get(0), "wrapper 0 is reused");
        assertSame(secondWrapper, second.get(1), "wrapper 1 is reused");
        assertEquals(2, CubicReplacement.pooledPartCount(context));
        assertEquals(List.of(), second.get(0).getQuads(Direction.DOWN));
        assertSame(east, second.get(0).getQuads(Direction.EAST));

        List<BlockModelPart> third = CubicReplacement.filterParts(
                context, List.of(part(down, east)), CubicVisibility.FACE_DOWN);
        assertSame(first, third);
        assertEquals(1, third.size());
        assertSame(firstWrapper, third.get(0));
        assertEquals(2, CubicReplacement.pooledPartCount(context));
    }

    @Test
    void reusableMaskCullHidesMissingFacesAndKeepsGeneralQuads() {
        CubicReplacement.MaskCull cull = new CubicReplacement.MaskCull();
        cull.set(CubicVisibility.FACE_DOWN | CubicVisibility.FACE_EAST);
        assertFalse(cull.test(null), "general quads must stay visible");
        assertFalse(cull.test(Direction.DOWN));
        assertFalse(cull.test(Direction.EAST));
        assertTrue(cull.test(Direction.UP));
        assertTrue(cull.test(Direction.NORTH));
        assertTrue(cull.test(Direction.SOUTH));
        assertTrue(cull.test(Direction.WEST));
        cull.set(0);
        for (Direction dir : Direction.values()) {
            assertTrue(cull.test(dir), "zero mask culls " + dir);
        }
        cull.set(CubicVisibility.FACE_MASK);
        for (Direction dir : Direction.values()) {
            assertFalse(cull.test(dir), "full mask keeps " + dir);
        }
    }

    @Test
    void indigoHookIsANoOpWhenDisabled() {
        CubicReplacement.setEnabled(false);
        assertFalse(CubicReplacement.renderIndigo(null, null, null, null, null, null, null));
    }

    static class PlainBlock {
    }

    static class CustomSideVisibility extends PlainBlock {
        protected boolean isSideInvisible(BlockState state, BlockState stateFrom, Direction direction) {
            return false;
        }
    }

    static final class InheritedCustomSideVisibility extends CustomSideVisibility {
    }
}

package dev.ferrum.sodium;

import dev.ferrum.nativebridge.NativeLoader;
import net.caffeinemc.mods.sodium.client.model.light.data.ArrayLightDataCache;
import net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess;
import net.caffeinemc.mods.sodium.client.model.light.data.QuadLightData;
import net.caffeinemc.mods.sodium.client.model.light.smooth.SmoothLightPipeline;
import net.caffeinemc.mods.sodium.client.model.quad.ModelQuadView;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class LightBridgeTest {
    private static final int WINDOW = 20;

    private SodiumBridge.ThreadState state;

    @BeforeAll
    static void loadNative() {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), NativeLoader.failure());
    }

    @BeforeEach
    void reset() {
        SodiumStats.reset();
        state = SodiumBridge.threadState();
        state.lightNativeSampleCounter = 0;
        state.lightNativePendingCount = 0;
        state.lightJavaSampleCounter = 0;
        state.lightJavaPendingCount = 0;
        state.lightJavaTimed = false;
        state.lightJavaPending = false;
        state.lightVerifyPending = false;
    }

    static int packedAt(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        int bl = (h & 15);
        if (bl == 0) {
            bl = 1;
        }
        int sl = (h >>> 4) & 15;
        float ao = ((h >>> 8) & 15) / 15.0f;
        int value = LightDataAccess.packBL(bl)
                | LightDataAccess.packSL(sl)
                | LightDataAccess.packAO(ao)
                | LightDataAccess.packLU((h >>> 12) & 15);
        if (((h >>> 16) & 3) == 0) {
            value |= LightDataAccess.packEM(true);
        }
        if (((h >>> 18) & 3) == 0) {
            value |= LightDataAccess.packOP(true);
        }
        if (((h >>> 20) & 7) == 0) {
            value |= LightDataAccess.packFO(true);
        }
        if (((h >>> 23) & 1) == 0) {
            value |= LightDataAccess.packFC(true);
        }
        return value;
    }

    static BlockRenderView fakeLevel(float base, float shadeAdd) {
        return (BlockRenderView) Proxy.newProxyInstance(
                LightBridgeTest.class.getClassLoader(),
                new Class<?>[]{BlockRenderView.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("getBrightness")) {
                        Direction dir = (Direction) args[0];
                        boolean shade = (Boolean) args[1];
                        return base + 0.03f * dir.ordinal() + (shade ? shadeAdd : 0.0f);
                    }
                    if (name.equals("toString")) {
                        return "FakeBlockRenderView";
                    }
                    if (name.equals("hashCode")) {
                        return System.identityHashCode(proxy);
                    }
                    if (name.equals("equals")) {
                        return proxy == args[0];
                    }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt == int.class) return 0;
                    if (rt == long.class) return 0L;
                    if (rt == float.class) return 0.0f;
                    if (rt == double.class) return 0.0d;
                    return null;
                });
    }

    static BlockRenderView throwingLevel() {
        return (BlockRenderView) Proxy.newProxyInstance(
                LightBridgeTest.class.getClassLoader(),
                new Class<?>[]{BlockRenderView.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getBrightness")) {
                        throw new IllegalStateException("brightness unavailable");
                    }
                    if (method.getName().equals("toString")) return "ThrowingBlockRenderView";
                    if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                    if (method.getName().equals("equals")) return proxy == args[0];
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt == int.class) return 0;
                    if (rt == long.class) return 0L;
                    if (rt == float.class) return 0.0f;
                    if (rt == double.class) return 0.0d;
                    return null;
                });
    }

    static final class FakeLightCache extends LightDataAccess {
        FakeLightCache(BlockRenderView level) {
            this.level = level;
        }

        @Override
        public int get(int x, int y, int z) {
            return packedAt(x, y, z);
        }
    }

    static final class TestArrayCache extends ArrayLightDataCache {
        int misses;

        TestArrayCache(BlockRenderView level) {
            super(level);
        }

        @Override
        public int get(int x, int y, int z) {
            misses++;
            return packedAt(x, y, z);
        }
    }

    private static ModelQuadView quad(int flags) {
        return (ModelQuadView) Proxy.newProxyInstance(
                LightBridgeTest.class.getClassLoader(),
                new Class<?>[]{ModelQuadView.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getFlags")) {
                        return flags;
                    }
                    if (method.getName().equals("toString")) {
                        return "FakeQuad";
                    }
                    if (method.getName().equals("hashCode")) {
                        return 43;
                    }
                    if (method.getName().equals("equals")) {
                        return proxy == args[0];
                    }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt == int.class) return 0;
                    if (rt == float.class) return 0.0f;
                    return null;
                });
    }

    private static QuadLightData javaReference(BlockRenderView level, BlockPos pos, Direction face,
                                               boolean shade, int flags) {
        FakeLightCache cache = new FakeLightCache(level);
        SmoothLightPipeline pipeline = new SmoothLightPipeline(cache);
        QuadLightData out = new QuadLightData();
        pipeline.calculate(quad(flags), pos, out, null, face, shade, false);
        return out;
    }

    private static void assertSameLight(QuadLightData expected, QuadLightData actual, String label) {
        assertArrayEquals(expected.lm, actual.lm, label + " lm");
        for (int i = 0; i < 4; i++) {
            assertEquals(Float.floatToIntBits(expected.br[i]),
                    Float.floatToIntBits(actual.br[i]),
                    label + " br[" + i + "] expected=" + expected.br[i] + " actual=" + actual.br[i]);
        }
    }

    @Test
    void hardcodedNeighborFaceOrderMatchesRealSodiumAoNeighborInfo() throws Exception {
        Class<?> aoInfo = Class.forName(
                "net.caffeinemc.mods.sodium.client.model.light.smooth.AoNeighborInfo");
        Method get = aoInfo.getDeclaredMethod("get", Direction.class);
        get.setAccessible(true);
        Field facesField = aoInfo.getField("faces");
        facesField.setAccessible(true);
        Field bridgeFaces = SodiumBridge.class.getDeclaredField("LIGHT_FACES");
        bridgeFaces.setAccessible(true);
        Direction[][] bridge = (Direction[][]) bridgeFaces.get(null);
        for (Direction dir : Direction.values()) {
            Object info = get.invoke(null, dir);
            Direction[] real = (Direction[]) facesField.get(info);
            assertArrayEquals(real, bridge[dir.ordinal()],
                    "AoNeighborInfo.faces changed for " + dir);
        }
    }

    @Test
    void tryLightMatchesRealSodiumSmoothLightingAcrossFacesAndBrightness() {
        float[][] settings = {{0.8f, 0.1f}, {0.37f, -0.07f}};
        BlockPos[] positions = {
                new BlockPos(0, 0, 0),
                new BlockPos(5, 7, -3),
                new BlockPos(-8, 20, 9),
                new BlockPos(100, -50, 200)
        };
        for (float[] setting : settings) {
            BlockRenderView javaLevel = fakeLevel(setting[0], setting[1]);
            BlockRenderView nativeLevel = fakeLevel(setting[0], setting[1]);
            FakeLightCache javaCache = new FakeLightCache(javaLevel);
            FakeLightCache nativeCache = new FakeLightCache(nativeLevel);
            for (BlockPos pos : positions) {
                for (Direction dir : Direction.values()) {
                    for (boolean shade : new boolean[]{false, true}) {
                        QuadLightData expected = new QuadLightData();
                        new SmoothLightPipeline(javaCache)
                                .calculate(quad(4), pos, expected, null, dir, shade, false);
                        QuadLightData actual = new QuadLightData();
                        assertTrue(SodiumBridge.tryLight(state, nativeCache, pos, dir, shade, actual));
                        assertSameLight(expected, actual,
                                "pos=" + pos + " dir=" + dir + " shade=" + shade + " base=" + setting[0]);
                    }
                }
            }
        }
        SodiumStats.Snapshot snap = SodiumStats.snapshot();
        assertEquals(0, snap.lightFallbacks());
        assertEquals(0, snap.lightMismatches());
    }

    @Test
    void parallelQuadFlagWithFullCubePositionAlsoMatchesJavaPath() {
        BlockPos pos = null;
        for (int x = 0; x < 16 && pos == null; x++) {
            for (int y = 0; y < 16 && pos == null; y++) {
                for (int z = 0; z < 16 && pos == null; z++) {
                    if (LightDataAccess.unpackFC(packedAt(x, y, z))) {
                        pos = new BlockPos(x, y, z);
                    }
                }
            }
        }
        assertNotNull(pos);
        BlockRenderView level = fakeLevel(0.72f, 0.05f);
        QuadLightData expected = javaReference(level, pos, Direction.NORTH, true, 2);
        QuadLightData actual = new QuadLightData();
        assertTrue(SodiumBridge.tryLight(state, new FakeLightCache(level), pos, Direction.NORTH, true, actual));
        assertSameLight(expected, actual, "parallel flag full cube");
    }

    @Test
    void arrayCacheFastPathSamplesMatchJavaReferenceAndHandleMisses() throws Exception {
        int xo = -5;
        int yo = -5;
        int zo = -5;
        BlockRenderView level = fakeLevel(0.66f, 0.12f);
        int[] light = new int[WINDOW * WINDOW * WINDOW];
        for (int z = 0; z < WINDOW; z++) {
            for (int y = 0; y < WINDOW; y++) {
                for (int x = 0; x < WINDOW; x++) {
                    light[(z * WINDOW + y) * WINDOW + x] = packedAt(xo + x, yo + y, zo + z);
                }
            }
        }
        TestArrayCache cache = new TestArrayCache(level);
        setField(cache, "xOffset", xo);
        setField(cache, "yOffset", yo);
        setField(cache, "zOffset", zo);
        setField(cache, "light", light);

        int[] samples = new int[10];
        int[] nativeSamples = new int[10];
        ByteBuffer outBuf = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
        int[] posCoords = {5, 7, 9};
        for (Direction dir : Direction.values()) {
            for (boolean shade : new boolean[]{false, true}) {
                QuadLightData expected = javaReference(level, new BlockPos(posCoords[0], posCoords[1], posCoords[2]),
                        dir, shade, 4);

                cache.misses = 0;
                SodiumBridge.computeLightSamplesFromArray(light, xo, yo, zo, cache,
                        posCoords[0], posCoords[1], posCoords[2], dir, samples);
                assertEquals(0, cache.misses, "fully populated window must not compute");
                long packed = dev.ferrum.nativebridge.FerrumNative.smoothLightFace(
                        samples[0], samples[1], samples[2], samples[3], samples[4],
                        samples[5], samples[6], samples[7], samples[8], samples[9],
                        dir.ordinal(), level.getBrightness(dir, shade), outBuf);
                assertFalse(SodiumBridge.isLightError(packed), "fast path error " + packed);
                QuadLightData fastOut = new QuadLightData();
                for (int i = 0; i < 4; i++) {
                    fastOut.lm[i] = SodiumBridge.unpackLightmap(packed, i);
                    fastOut.br[i] = outBuf.asFloatBuffer().get(i);
                }
                assertSameLight(expected, fastOut, "array fast dir=" + dir + " shade=" + shade);

                int[] empty = new int[light.length];
                cache.misses = 0;
                SodiumBridge.computeLightSamplesFromArray(empty, xo, yo, zo, cache,
                        posCoords[0], posCoords[1], posCoords[2], dir, nativeSamples);
                assertTrue(cache.misses >= 8 && cache.misses <= 11,
                        "unexpected miss count " + cache.misses + " for dir=" + dir);
                assertArrayEquals(samples, nativeSamples, "miss samples dir=" + dir);

                int[] partial = light.clone();
                for (int i = 0; i < partial.length; i++) {
                    if (i % 3 != 0) {
                        partial[i] = 0;
                    }
                }
                cache.misses = 0;
                SodiumBridge.computeLightSamplesFromArray(partial, xo, yo, zo, cache,
                        posCoords[0], posCoords[1], posCoords[2], dir, nativeSamples);
                assertArrayEquals(samples, nativeSamples, "partial warm samples dir=" + dir);

                QuadLightData genericOut = new QuadLightData();
                assertTrue(SodiumBridge.tryLight(state, cache,
                        new BlockPos(posCoords[0], posCoords[1], posCoords[2]), dir, shade, genericOut));
                assertSameLight(expected, genericOut, "array generic dir=" + dir + " shade=" + shade);
            }
        }
    }

    @Test
    void tryLightSamplesEvery64FacesAndTracksPendingCount() {
        BlockRenderView level = fakeLevel(0.8f, 0.1f);
        FakeLightCache cache = new FakeLightCache(level);
        BlockPos pos = new BlockPos(1, 2, 3);
        QuadLightData out = new QuadLightData();
        for (int i = 0; i < 64; i++) {
            assertTrue(SodiumBridge.tryLight(state, cache, pos, Direction.UP, true, out));
        }
        SodiumStats.Snapshot first = SodiumStats.snapshot();
        assertEquals(64, first.lightNativeCount());
        assertEquals(1, first.lightNativeSamples());
        assertTrue(first.lightNativeWallNs() > 0.0);
        assertEquals(0, state.lightNativePendingCount);

        for (int i = 0; i < 5; i++) {
            assertTrue(SodiumBridge.tryLight(state, cache, pos, Direction.UP, true, out));
        }
        assertEquals(5, state.lightNativePendingCount);
        assertEquals(1, SodiumStats.snapshot().lightNativeSamples());

        for (int i = 0; i < 59; i++) {
            assertTrue(SodiumBridge.tryLight(state, cache, pos, Direction.UP, true, out));
        }
        SodiumStats.Snapshot second = SodiumStats.snapshot();
        assertEquals(128, second.lightNativeCount());
        assertEquals(2, second.lightNativeSamples());
        assertEquals(0, state.lightNativePendingCount);
    }

    @Test
    void tryLightDecrementsPendingCountWhenGatherThrows() {
        BlockRenderView level = throwingLevel();
        FakeLightCache cache = new FakeLightCache(level);
        QuadLightData out = new QuadLightData();
        assertThrows(IllegalStateException.class,
                () -> SodiumBridge.tryLight(state, cache, new BlockPos(0, 0, 0), Direction.DOWN, false, out));
        assertEquals(0, state.lightNativePendingCount);
        SodiumStats.Snapshot snap = SodiumStats.snapshot();
        assertEquals(0, snap.lightNativeCount());
        assertEquals(0, snap.lightNativeSamples());
        assertEquals(0, snap.lightFallbacks());
    }

    @Test
    void tryLightErrorCodeFallsBackAndExcludesFailedFaceFromPendingBatch() throws Exception {
        BlockRenderView level = fakeLevel(0.75f, 0.08f);
        FakeLightCache cache = new FakeLightCache(level);
        BlockPos pos = new BlockPos(2, 3, 4);
        QuadLightData out = new QuadLightData();
        ByteBuffer original = state.lightOutBuf;
        try {
            Field outField = SodiumBridge.ThreadState.class.getDeclaredField("lightOutBuf");
            outField.setAccessible(true);
            outField.set(state, ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()));

            assertFalse(SodiumBridge.tryLight(state, cache, pos, Direction.NORTH, true, out));
            assertEquals(0, state.lightNativePendingCount);
            SodiumStats.Snapshot failed = SodiumStats.snapshot();
            assertEquals(0, failed.lightNativeCount());
            assertEquals(1, failed.lightFallbacks());

            outField.set(state, ByteBuffer.allocate(16).order(ByteOrder.nativeOrder()));
            assertFalse(SodiumBridge.tryLight(state, cache, pos, Direction.SOUTH, false, out));
            assertEquals(2, SodiumStats.snapshot().lightFallbacks());
            assertEquals(0, state.lightNativePendingCount);

            SodiumBridge.markLightVerify(state);
            SodiumBridge.verifyLight(cache, pos, Direction.NORTH, true, out);
            assertFalse(state.lightVerifyPending);
            assertEquals(3, SodiumStats.snapshot().lightFallbacks());
            assertEquals(0, SodiumStats.snapshot().lightVerifyCount());
            assertEquals(0, SodiumStats.snapshot().lightMismatches());
        } finally {
            Field outField = SodiumBridge.ThreadState.class.getDeclaredField("lightOutBuf");
            outField.setAccessible(true);
            outField.set(state, original);
        }
        assertTrue(SodiumBridge.tryLight(state, cache, pos, Direction.NORTH, true, out));
        for (int i = 0; i < 61; i++) {
            assertTrue(SodiumBridge.tryLight(state, cache, pos, Direction.NORTH, true, out));
        }
        SodiumStats.Snapshot recovered = SodiumStats.snapshot();
        assertEquals(62, recovered.lightNativeCount(), "failed faces must be excluded from the batch");
        assertEquals(1, recovered.lightNativeSamples());
        assertEquals(0, state.lightNativePendingCount);
        assertEquals(3, recovered.lightFallbacks());
    }

    @Test
    void javaBaselineTimingSamplesEvery64FacesAndClearsThrownFaceState() {
        for (int i = 0; i < 64; i++) {
            SodiumBridge.onLightJavaHead(state);
            SodiumBridge.onLightJavaReturn(state);
        }
        SodiumStats.Snapshot first = SodiumStats.snapshot();
        assertEquals(64, first.lightJavaCount());
        assertEquals(1, first.lightJavaSamples());
        assertTrue(first.lightJavaWallNs() > 0.0);
        assertEquals(0, state.lightJavaPendingCount);

        for (int i = 0; i < 5; i++) {
            SodiumBridge.onLightJavaHead(state);
        }
        assertEquals(5, state.lightJavaPendingCount);
        assertTrue(state.lightJavaPending);
        SodiumBridge.clearLightFacePending(state);
        assertEquals(0, state.lightJavaPendingCount);
        assertFalse(state.lightJavaPending);
        assertEquals(0, state.lightJavaSampleCounter);
        SodiumBridge.onLightJavaReturn(state);
        assertEquals(64, SodiumStats.snapshot().lightJavaCount());

        for (int i = 0; i < 63; i++) {
            SodiumBridge.onLightJavaHead(state);
            SodiumBridge.onLightJavaReturn(state);
        }
        SodiumBridge.onLightJavaHead(state);
        assertTrue(state.lightJavaTimed);
        assertEquals(64, state.lightJavaPendingCount);
        SodiumBridge.clearLightFacePending(state);
        assertFalse(state.lightJavaTimed);
        assertEquals(0, state.lightJavaPendingCount);
        SodiumBridge.onLightJavaReturn(state);
        assertEquals(64, SodiumStats.snapshot().lightJavaCount());
        assertEquals(1, SodiumStats.snapshot().lightJavaSamples());

        for (int i = 0; i < 64; i++) {
            SodiumBridge.onLightJavaHead(state);
            SodiumBridge.onLightJavaReturn(state);
        }
        assertEquals(128, SodiumStats.snapshot().lightJavaCount());
        assertEquals(2, SodiumStats.snapshot().lightJavaSamples());
    }

    @Test
    void verifyLightComparesBitwiseAndDetectsMismatches() {
        BlockRenderView level = fakeLevel(0.64f, 0.09f);
        FakeLightCache cache = new FakeLightCache(level);
        BlockPos pos = new BlockPos(3, 4, 5);
        Direction dir = Direction.EAST;
        QuadLightData out = javaReference(level, pos, dir, true, 4);

        SodiumBridge.verifyLight(cache, pos, dir, true, out);
        assertEquals(0, SodiumStats.snapshot().lightVerifyCount());

        SodiumBridge.markLightVerify(state);
        SodiumBridge.verifyLight(cache, pos, dir, true, out);
        SodiumStats.Snapshot ok = SodiumStats.snapshot();
        assertEquals(1, ok.lightVerifyCount());
        assertEquals(0, ok.lightMismatches());
        assertFalse(state.lightVerifyPending);

        int expectedLm = out.lm[2];
        out.lm[2] = expectedLm ^ 0x001001;
        SodiumBridge.markLightVerify(state);
        SodiumBridge.verifyLight(cache, pos, dir, true, out);
        assertEquals(expectedLm ^ 0x001001, out.lm[2], "verify must not modify Java output");
        SodiumStats.Snapshot badLm = SodiumStats.snapshot();
        assertEquals(2, badLm.lightVerifyCount());
        assertEquals(1, badLm.lightMismatches());
        out.lm[2] = expectedLm;

        float expectedBr = out.br[1];
        out.br[1] = Math.nextUp(expectedBr);
        SodiumBridge.markLightVerify(state);
        SodiumBridge.verifyLight(cache, pos, dir, true, out);
        SodiumStats.Snapshot badBr = SodiumStats.snapshot();
        assertEquals(3, badBr.lightVerifyCount());
        assertEquals(2, badBr.lightMismatches());
        out.br[1] = expectedBr;

        SodiumBridge.markLightVerify(state);
        SodiumBridge.verifyLight(cache, pos, dir, true, out);
        assertEquals(4, SodiumStats.snapshot().lightVerifyCount());
        assertEquals(2, SodiumStats.snapshot().lightMismatches());
    }

    @Test
    void javaBaselineReturnReportsSampledFaceForPairedVerifyTiming() {
        assertEquals(-1L, SodiumBridge.onLightJavaReturn(state));
        for (int i = 0; i < 63; i++) {
            SodiumBridge.onLightJavaHead(state);
            assertEquals(-1L, SodiumBridge.onLightJavaReturn(state), "face " + i);
        }
        SodiumBridge.onLightJavaHead(state);
        long sampledJava = SodiumBridge.onLightJavaReturn(state);
        assertTrue(sampledJava >= 0L, "64th face should report its Java wall time");
        assertEquals(64, SodiumStats.snapshot().lightJavaCount());
        assertEquals(1, SodiumStats.snapshot().lightJavaSamples());
    }

    @Test
    void verifyLightRecordsSameFacePairedTimingOnlyWhenRequested() throws Exception {
        BlockRenderView level = fakeLevel(0.64f, 0.09f);
        FakeLightCache cache = new FakeLightCache(level);
        BlockPos pos = new BlockPos(3, 4, 5);
        Direction dir = Direction.EAST;
        QuadLightData out = javaReference(level, pos, dir, true, 4);

        SodiumBridge.markLightVerify(state);
        SodiumBridge.verifyLight(cache, pos, dir, true, out);
        assertEquals(0, SodiumStats.snapshot().lightVerifyPairCount());
        assertEquals(1, SodiumStats.snapshot().lightVerifyCount());

        SodiumBridge.markLightVerify(state);
        SodiumBridge.verifyLight(cache, pos, dir, true, out, 800L);
        SodiumStats.Snapshot paired = SodiumStats.snapshot();
        assertEquals(2, paired.lightVerifyCount());
        assertEquals(1, paired.lightVerifyPairCount());
        assertEquals(800.0, paired.lightVerifyPairJavaNs(), 1e-9);
        assertTrue(paired.lightVerifyPairNativeNs() > 0.0);
        assertEquals(800.0 / paired.lightVerifyPairNativeNs(), paired.lightVerifyPairRatio(), 1e-9);

        ByteBuffer original = state.lightOutBuf;
        try {
            Field outField = SodiumBridge.ThreadState.class.getDeclaredField("lightOutBuf");
            outField.setAccessible(true);
            outField.set(state, ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()));
            SodiumBridge.markLightVerify(state);
            SodiumBridge.verifyLight(cache, pos, dir, true, out, 800L);
        } finally {
            Field outField = SodiumBridge.ThreadState.class.getDeclaredField("lightOutBuf");
            outField.setAccessible(true);
            outField.set(state, original);
        }
        SodiumStats.Snapshot fallback = SodiumStats.snapshot();
        assertEquals(2, fallback.lightVerifyCount());
        assertEquals(1, fallback.lightVerifyPairCount());
        assertEquals(1, fallback.lightFallbacks());
        assertEquals(0, fallback.lightMismatches());
    }

    @Test
    void verifyLightClearsPendingFlagWhenGatherThrows() {
        FakeLightCache cache = new FakeLightCache(throwingLevel());
        SodiumBridge.markLightVerify(state);
        QuadLightData out = new QuadLightData();
        assertThrows(IllegalStateException.class,
                () -> SodiumBridge.verifyLight(cache, new BlockPos(0, 0, 0), Direction.UP, false, out));
        assertFalse(state.lightVerifyPending);
        assertEquals(0, SodiumStats.snapshot().lightVerifyCount());
    }

    @Test
    void lightErrorAndUnpackHelpers() {
        assertFalse(SodiumBridge.isLightError(0L));
        assertTrue(SodiumBridge.isLightError(1L));
        assertTrue(SodiumBridge.isLightError(2L));
        assertTrue(SodiumBridge.isLightError(3L));
        assertFalse(SodiumBridge.isLightError(0x8000_0000_0000_0000L));
        assertFalse(SodiumBridge.isLightError(~0L & ~0x3L));

        int[] lm = {0x00BB_00A8, 0x00DD_00CC, 0x0080_0000, 0x00FF_00FC};
        long packed = 0L;
        for (int i = 0; i < 4; i++) {
            long lane = (lm[i] & 0xFF) | ((lm[i] >> 8) & 0xFF00);
            packed |= lane << (i * 16);
        }
        assertFalse(SodiumBridge.isLightError(packed));
        assertTrue(packed < 0, "top sky-light lane should set the sign bit");
        for (int i = 0; i < 4; i++) {
            int unpacked = SodiumBridge.unpackLightmap(packed, i);
            assertEquals(lm[i] & 0x00FF_00FF, unpacked, "lane " + i);
        }
    }

    @Test
    void nativeSmoothLightFaceErrorContracts() {
        ByteBuffer out = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
        assertEquals(1L, dev.ferrum.nativebridge.FerrumNative.smoothLightFace(
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1.0f, ByteBuffer.allocate(16)));
        assertEquals(2L, dev.ferrum.nativebridge.FerrumNative.smoothLightFace(
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1.0f, ByteBuffer.allocateDirect(8)));
        assertEquals(3L, dev.ferrum.nativebridge.FerrumNative.smoothLightFace(
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, 1.0f, out));
        assertEquals(3L, dev.ferrum.nativebridge.FerrumNative.smoothLightFace(
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 6, 1.0f, out));
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name + " on " + target.getClass());
    }
}

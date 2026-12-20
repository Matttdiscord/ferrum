package dev.ferrum.sodium;

import dev.ferrum.nativebridge.FerrumNative;
import dev.ferrum.nativebridge.NativeLoader;
import net.caffeinemc.mods.sodium.client.util.color.BoxBlur;
import net.caffeinemc.mods.sodium.client.world.biome.LevelBiomeSlice;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeEffects;
import net.minecraft.world.biome.ColorResolver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@SuppressWarnings("unchecked")
class ColorBridgeTest {
    private static final int BIOME_CELLS = 12 * 12 * 12;
    private static final int BIAS_SHORTS = BIOME_CELLS * 3;

    private static Field bootstrapInitialized;
    private static boolean bootstrapOriginal;
    private static Constructor<Biome> biomeConstructor;

    private SodiumBridge.ThreadState state;

    @BeforeAll
    static void setupMinecraftClasses() throws Exception {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), NativeLoader.failure());

        Class<?> bootstrap = Class.forName("net.minecraft.Bootstrap");
        bootstrapInitialized = bootstrap.getDeclaredField("initialized");
        bootstrapInitialized.setAccessible(true);
        bootstrapOriginal = bootstrapInitialized.getBoolean(null);
        bootstrapInitialized.setBoolean(null, true);

        biomeConstructor = Biome.class.getDeclaredConstructor(
                Class.forName("net.minecraft.world.biome.Biome$Weather"),
                Class.forName("net.minecraft.world.attribute.EnvironmentAttributeMap"),
                BiomeEffects.class,
                Class.forName("net.minecraft.world.biome.GenerationSettings"),
                Class.forName("net.minecraft.world.biome.SpawnSettings"));
        biomeConstructor.setAccessible(true);
    }

    @AfterAll
    static void restoreMinecraftClasses() throws Exception {
        if (bootstrapInitialized != null) {
            bootstrapInitialized.setBoolean(null, bootstrapOriginal);
        }
    }

    @BeforeEach
    void reset() {
        SodiumStats.reset();
        state = SodiumBridge.threadState();
        state.hasSnapshot = false;
        state.snapshotOwner = null;
        state.snapshotStamp = 0L;
        state.cachedResolver = null;
        state.paletteSize = 0;
        state.palette = new Biome[64];
        FerrumNative.biomeSnapshot(
                ByteBuffer.allocateDirect(BIOME_CELLS * 2).order(ByteOrder.nativeOrder()),
                ByteBuffer.allocateDirect(BIAS_SHORTS * 2).order(ByteOrder.nativeOrder()),
                ByteBuffer.allocateDirect(BIOME_CELLS).order(ByteOrder.nativeOrder()),
                0, 0, 0, 16, 16, 16, 31, 35, 31, -1);
    }

    private static Biome biome(int water, int grass, int foliage, int dry,
                               BiomeEffects.GrassColorModifier modifier) {
        try {
            BiomeEffects effects = new BiomeEffects(water, Optional.of(foliage), Optional.of(dry),
                    Optional.of(grass), modifier);
            return biomeConstructor.newInstance(null, null, effects, null, null);
        } catch (Exception e) {
            throw new AssertionError("failed to construct test Biome", e);
        }
    }

    private static Biome normalBiome(int seed) {
        return biome(0x102030 + seed * 0x010307, 0x405060 + seed * 0x020408,
                0x708090 + seed * 0x010203, 0x90A0B0 + seed * 0x030507,
                BiomeEffects.GrassColorModifier.NONE);
    }

    private static Biome swampBiome(int seed) {
        return biome(0x203040 + seed * 0x010307, 0x506070 + seed * 0x020408,
                0x8090A0 + seed * 0x010203, 0xA0B0C0 + seed * 0x030507,
                BiomeEffects.GrassColorModifier.SWAMP);
    }

    @SuppressWarnings("unchecked")
    private static RegistryEntry<Biome>[] entries(Biome[] palette, long seed) {
        Random random = new Random(seed);
        RegistryEntry<Biome>[] entries = new RegistryEntry[BIOME_CELLS];
        for (int i = 0; i < BIOME_CELLS; i++) {
            Biome biome = palette[i < palette.length ? i : random.nextInt(palette.length)];
            entries[i] = RegistryEntry.of(biome);
        }
        return entries;
    }

    private static boolean[] uniform(boolean value) {
        boolean[] uniform = new boolean[BIOME_CELLS];
        Arrays.fill(uniform, value);
        return uniform;
    }

    private static short[] bias(long seed) {
        Random random = new Random(seed);
        short[] data = new short[BIAS_SHORTS];
        for (int i = 0; i < BIOME_CELLS; i++) {
            for (int a = 0; a < 3; a++) {
                data[i * 3 + a] = (short) (random.nextInt(1024) - 512);
            }
        }
        return data;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static LevelBiomeSlice slice(RegistryEntry<Biome>[] entries, boolean[] uniform,
                                         short[] bias, int blockX, int blockY, int blockZ) {
        try {
            LevelBiomeSlice slice = new LevelBiomeSlice();
            setField(slice, "biomes", entries);
            setField(slice, "uniform", uniform);
            setField(slice, "blockX", blockX);
            setField(slice, "blockY", blockY);
            setField(slice, "blockZ", blockZ);
            LevelBiomeSlice.BiasMap map = (LevelBiomeSlice.BiasMap) getField(slice, "bias");
            for (int i = 0; i < BIOME_CELLS; i++) {
                map.set(i, bias[i * 3], bias[i * 3 + 1], bias[i * 3 + 2]);
            }
            return slice;
        } catch (Exception e) {
            throw new AssertionError("failed to construct test LevelBiomeSlice", e);
        }
    }

    private static Object getField(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static int[] javaReference(LevelBiomeSlice slice, int relY, ColorResolver resolver,
                                       int minBlockY, int minBlockX, int minBlockZ,
                                       int maxBlockX, int maxBlockZ, int blendRadius) {
        int blockY = minBlockY + relY;
        int x0 = minBlockX - blendRadius;
        int z0 = minBlockZ - blendRadius;
        int x1 = maxBlockX + blendRadius;
        int z1 = maxBlockZ + blendRadius;
        int width = x1 - x0 + 1;
        assertEquals(width, z1 - z0 + 1);
        int[] buffer = new int[width * width];
        for (int z = z0; z <= z1; z++) {
            int row = (z - z0) * width;
            for (int x = x0; x <= x1; x++) {
                Biome biome = slice.getBiome(x, blockY, z).value();
                buffer[row + (x - x0)] = resolver.getColor(biome, (double) x, (double) z);
            }
        }
        if (blendRadius > 0) {
            int[] temp = new int[buffer.length];
            BoxBlur.blur(buffer, temp, width, width, blendRadius);
        }
        return buffer;
    }

    private static boolean snapshot(Object owner, long stamp, RegistryEntry<Biome>[] entries,
                                    boolean[] uniform, short[] bias, int blendRadius) {
        return SodiumBridge.ensureColorSnapshot(owner, stamp, entries, uniform, bias,
                0, 0, 0,
                16, 16, 16, 31, 35, 31,
                blendRadius);
    }

    @Test
    void fillMatchesRealSodiumReferenceAcrossResolversRadiiAndY() {
        ColorResolver[] resolvers = {
                BiomeColors.GRASS_COLOR, BiomeColors.FOLIAGE_COLOR,
                BiomeColors.DRY_FOLIAGE_COLOR, BiomeColors.WATER_COLOR
        };
        Biome[] palette = {normalBiome(1), normalBiome(2), normalBiome(3)};
        RegistryEntry<Biome>[] entries = entries(palette, 0xC0FFEE);
        short[] bias = bias(0xBEEF);
        int minBlockY = 16;

        for (int radius : new int[]{0, 1, 2, 3}) {
            SodiumStats.reset();
            state.hasSnapshot = false;
            state.cachedResolver = null;
            Object owner = new Object();
            assertTrue(snapshot(owner, radius, entries, uniform(false), bias, radius));
            assertTrue(state.hasSnapshot);
            assertEquals(3, state.paletteSize, "palette should deduplicate biome instances");

            LevelBiomeSlice referenceSlice = slice(entries, uniform(false), bias, 0, 0, 0);
            for (ColorResolver resolver : resolvers) {
                for (int relY : new int[]{0, 7, 19}) {
                    int[] expected = javaReference(referenceSlice, relY, resolver,
                            minBlockY, 16, 16, 31, 31, radius);
                    int[] out = new int[expected.length];
                    assertTrue(SodiumBridge.tryFillColor(relY, resolver, out),
                            "native fill failed radius=" + radius + " resolver=" + resolver + " relY=" + relY);
                    assertArrayEquals(expected, out,
                            "radius=" + radius + " resolver=" + resolver + " relY=" + relY);
                }
            }
            SodiumStats.Snapshot snap = SodiumStats.snapshot();
            assertEquals(4 * 3, snap.colorNativeCount());
            assertEquals(0, snap.colorFallbacks());
            assertEquals(0, snap.colorSkipped());
            assertEquals(0, snap.colorMismatches());
        }
    }

    @Test
    void uniformAndSingleBiomeFixturesMatchReference() {
        Biome[] palette = {normalBiome(10), normalBiome(11), normalBiome(12)};
        RegistryEntry<Biome>[] entries = entries(palette, 77);
        short[] bias = bias(88);
        assertTrue(snapshot(new Object(), 1, entries, uniform(true), bias, 2));
        LevelBiomeSlice slice = slice(entries, uniform(true), bias, 0, 0, 0);
        int[] expected = javaReference(slice, 5, BiomeColors.GRASS_COLOR, 16, 16, 16, 31, 31, 2);
        int[] out = new int[expected.length];
        assertTrue(SodiumBridge.tryFillColor(5, BiomeColors.GRASS_COLOR, out));
        assertArrayEquals(expected, out);

        state.hasSnapshot = false;
        state.cachedResolver = null;
        Biome single = normalBiome(42);
        RegistryEntry<Biome>[] same = entries(new Biome[]{single}, 1);
        assertTrue(snapshot(new Object(), 2, same, uniform(false), bias, 1));
        assertEquals(1, state.paletteSize);
        LevelBiomeSlice sameSlice = slice(same, uniform(false), bias, 0, 0, 0);
        int[] expectedSame = javaReference(sameSlice, 3, BiomeColors.WATER_COLOR, 16, 16, 16, 31, 31, 1);
        int[] outSame = new int[expectedSame.length];
        assertTrue(SodiumBridge.tryFillColor(3, BiomeColors.WATER_COLOR, outSame));
        assertArrayEquals(expectedSame, outSame);
    }

    @Test
    void verifyColorComparesAgainstJavaOutputAndFlagsMismatch() {
        Biome[] palette = {normalBiome(20), normalBiome(21)};
        RegistryEntry<Biome>[] entries = entries(palette, 99);
        short[] bias = bias(101);
        assertTrue(snapshot(new Object(), 5, entries, uniform(false), bias, 1));
        LevelBiomeSlice slice = slice(entries, uniform(false), bias, 0, 0, 0);
        int[] expected = javaReference(slice, 4, BiomeColors.FOLIAGE_COLOR, 16, 16, 16, 31, 31, 1);

        int[] out = expected.clone();
        assertTrue(SodiumBridge.verifyColor(4, BiomeColors.FOLIAGE_COLOR, out, 2_000_000L, 1_000_000L));
        SodiumStats.Snapshot ok = SodiumStats.snapshot();
        assertEquals(1, ok.colorVerifyCount());
        assertEquals(1, ok.colorNativeCount());
        assertEquals(0, ok.colorMismatches());
        assertEquals(0, ok.colorFallbacks());
        assertArrayEquals(expected, out, "verify must not modify the Java buffer");

        int index = expected.length / 2;
        int saved = out[index];
        out[index] = saved ^ 0x000101;
        assertTrue(SodiumBridge.verifyColor(4, BiomeColors.FOLIAGE_COLOR, out, 2_000_000L, 1_000_000L));
        SodiumStats.Snapshot bad = SodiumStats.snapshot();
        assertEquals(2, bad.colorVerifyCount());
        assertEquals(2, bad.colorNativeCount());
        assertEquals(1, bad.colorMismatches());
        assertEquals(saved ^ 0x000101, out[index]);
        out[index] = saved;

        int[] filled = new int[expected.length];
        assertTrue(SodiumBridge.tryFillColor(4, BiomeColors.FOLIAGE_COLOR, filled));
        assertArrayEquals(expected, filled);
        assertEquals(3, SodiumStats.snapshot().colorNativeCount());
        assertEquals(1, SodiumStats.snapshot().colorMismatches());
    }

    @Test
    void unsupportedResolversAndSwampGrassAreSkipped() {
        ColorResolver custom = (biome, x, z) -> 0xFF123456;

        Biome[] normalPalette = {normalBiome(30), normalBiome(31)};
        RegistryEntry<Biome>[] entries = entries(normalPalette, 33);
        short[] bias = bias(35);
        assertTrue(snapshot(new Object(), 10, entries, uniform(false), bias, 1));
        int[] out = new int[18 * 18];
        assertFalse(SodiumBridge.tryFillColor(0, custom, out));
        assertEquals(1, SodiumStats.snapshot().colorSkipped());
        assertEquals(0, SodiumStats.snapshot().colorNativeCount());
        assertFalse(SodiumBridge.verifyColor(0, custom, out, 1, 1));
        assertEquals(2, SodiumStats.snapshot().colorSkipped());

        state.hasSnapshot = false;
        state.cachedResolver = null;
        Biome[] swampPalette = {swampBiome(40), normalBiome(41)};
        RegistryEntry<Biome>[] swampEntries = entries(swampPalette, 44);
        short[] swampBias = bias(45);
        assertTrue(snapshot(new Object(), 11, swampEntries, uniform(false), swampBias, 1));
        int[] grassOut = new int[18 * 18];
        assertFalse(SodiumBridge.tryFillColor(0, BiomeColors.GRASS_COLOR, grassOut));
        assertEquals(3, SodiumStats.snapshot().colorSkipped(), "swamp grass should be skipped");

        LevelBiomeSlice swampSlice = slice(swampEntries, uniform(false), swampBias, 0, 0, 0);
        for (ColorResolver resolver : new ColorResolver[]{
                BiomeColors.WATER_COLOR, BiomeColors.FOLIAGE_COLOR, BiomeColors.DRY_FOLIAGE_COLOR}) {
            int[] expected = javaReference(swampSlice, 2, resolver, 16, 16, 16, 31, 31, 1);
            int[] result = new int[expected.length];
            assertTrue(SodiumBridge.tryFillColor(2, resolver, result),
                    "resolver " + resolver + " must still run with swamp present");
            assertArrayEquals(expected, result);
        }
        assertEquals(0, SodiumStats.snapshot().colorFallbacks());
    }

    @Test
    void snapshotValidationCacheAndErrorPaths() {
        Biome[] palette = {normalBiome(50), normalBiome(51)};
        RegistryEntry<Biome>[] entries = entries(palette, 55);
        short[] bias = bias(56);
        int[] out = new int[16 * 16];

        assertFalse(SodiumBridge.tryFillColor(0, BiomeColors.GRASS_COLOR, out));
        assertFalse(SodiumBridge.verifyColor(0, BiomeColors.GRASS_COLOR, out, 1, 1));
        assertEquals(0, SodiumStats.snapshot().colorNativeCount());
        assertEquals(0, SodiumStats.snapshot().colorFallbacks());
        assertEquals(0, SodiumStats.snapshot().colorSkipped());

        assertFalse(SodiumBridge.ensureColorSnapshot(new Object(), 1, null, uniform(false), bias,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        assertFalse(SodiumBridge.ensureColorSnapshot(new Object(), 1, entries, null, bias,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        assertFalse(SodiumBridge.ensureColorSnapshot(new Object(), 1, entries, uniform(false), null,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        RegistryEntry<Biome>[] shortEntries = new RegistryEntry[BIOME_CELLS - 1];
        assertFalse(SodiumBridge.ensureColorSnapshot(new Object(), 1, shortEntries, uniform(false), bias,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        RegistryEntry<Biome>[] nullCell = entries.clone();
        nullCell[17] = null;
        assertFalse(SodiumBridge.ensureColorSnapshot(new Object(), 1, nullCell, uniform(false), bias,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        assertEquals(5, SodiumStats.snapshot().colorFallbacks());
        assertFalse(state.hasSnapshot);

        Object owner = new Object();
        assertTrue(SodiumBridge.ensureColorSnapshot(owner, 100, entries, uniform(false), bias,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 1));
        assertTrue(state.hasSnapshot);
        assertTrue(SodiumBridge.ensureColorSnapshot(owner, 100, null, null, null,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 1));
        assertEquals(5, SodiumStats.snapshot().colorFallbacks());

        assertFalse(SodiumBridge.ensureColorSnapshot(owner, 101, entries, uniform(false), bias,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 33));
        assertEquals(6, SodiumStats.snapshot().colorFallbacks());
        assertFalse(state.hasSnapshot);
        assertFalse(SodiumBridge.tryFillColor(0, BiomeColors.GRASS_COLOR, out));

        assertFalse(SodiumBridge.ensureColorSnapshot(owner, 102, entries, uniform(false), bias,
                0, 0, 0, 16, 16, 16, 31, 35, 32, 0));
        assertEquals(7, SodiumStats.snapshot().colorFallbacks());
        assertFalse(state.hasSnapshot);

        assertTrue(SodiumBridge.ensureColorSnapshot(owner, 103, entries, uniform(false), bias,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 1));
        SodiumStats.reset();
        int cells = 18 * 18;
        int[] good = new int[cells];
        assertFalse(SodiumBridge.tryFillColor(-1, BiomeColors.GRASS_COLOR, good), "negative relY");
        assertFalse(SodiumBridge.tryFillColor(20, BiomeColors.GRASS_COLOR, good), "relY == height");
        assertEquals(2, SodiumStats.snapshot().colorFallbacks());
        int fallbacksBefore = 2;
        assertFalse(SodiumBridge.tryFillColor(0, BiomeColors.GRASS_COLOR, new int[cells - 1]),
                "short output buffer");
        assertEquals(fallbacksBefore + 1, SodiumStats.snapshot().colorFallbacks());
        assertFalse(SodiumBridge.tryFillColor(0, BiomeColors.GRASS_COLOR, new int[cells + 1]),
                "oversized output buffer must not be silently accepted");
        assertEquals(fallbacksBefore + 2, SodiumStats.snapshot().colorFallbacks());
        assertFalse(SodiumBridge.verifyColor(0, BiomeColors.GRASS_COLOR, new int[cells - 1], 1, 1));
        assertEquals(fallbacksBefore + 3, SodiumStats.snapshot().colorFallbacks());
        assertEquals(0, SodiumStats.snapshot().colorNativeCount());

        assertTrue(SodiumBridge.tryFillColor(0, BiomeColors.GRASS_COLOR, good));
        assertEquals(1, SodiumStats.snapshot().colorNativeCount());
    }

    @Test
    void paletteGrowsBeyondSixtyFourDistinctBiomes() {
        Biome[] palette = new Biome[70];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = normalBiome(100 + i);
        }
        RegistryEntry<Biome>[] entries = entries(palette, 0x7777);
        short[] bias = bias(0x8888);
        assertTrue(snapshot(new Object(), 9, entries, uniform(false), bias, 0));
        assertEquals(70, state.paletteSize);
        assertTrue(state.palette.length >= 70);

        LevelBiomeSlice slice = slice(entries, uniform(false), bias, 0, 0, 0);
        int[] expected = javaReference(slice, 1, BiomeColors.WATER_COLOR, 16, 16, 16, 31, 31, 0);
        int[] out = new int[expected.length];
        assertTrue(SodiumBridge.tryFillColor(1, BiomeColors.WATER_COLOR, out));
        assertArrayEquals(expected, out);
    }

    @Test
    void nativeBiomeSnapshotAndFillErrorContracts() {
        int cells = 16 * 16;
        ByteBuffer biomesBuf = ByteBuffer.allocateDirect(BIOME_CELLS * 2).order(ByteOrder.nativeOrder());
        ByteBuffer biasBuf = ByteBuffer.allocateDirect(BIAS_SHORTS * 2).order(ByteOrder.nativeOrder());
        ByteBuffer uniformBuf = ByteBuffer.allocateDirect(BIOME_CELLS).order(ByteOrder.nativeOrder());
        ShortBuffer biomesView = biomesBuf.asShortBuffer();
        ShortBuffer biasView = biasBuf.asShortBuffer();
        for (int i = 0; i < BIOME_CELLS; i++) {
            biomesView.put(i, (short) (i % 2));
        }
        for (int i = 0; i < BIAS_SHORTS; i++) {
            biasView.put(i, (short) ((i * 17) % 1024 - 512));
        }
        for (int i = 0; i < BIOME_CELLS; i++) {
            uniformBuf.put(i, (byte) 0);
        }

        assertEquals(-1, FerrumNative.biomeSnapshot(biomesBuf, biasBuf, uniformBuf,
                0, 0, 0, 16, 16, 16, 31, 35, 31, -1));
        assertEquals(-6, FerrumNative.biomeSnapshot(biomesBuf, biasBuf, uniformBuf,
                0, 0, 0, 16, 16, 16, 31, 35, 32, 0));

        assertEquals(-2, FerrumNative.biomeSnapshot(ByteBuffer.allocate(BIOME_CELLS * 2), biasBuf, uniformBuf,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        assertEquals(-3, FerrumNative.biomeSnapshot(biomesBuf, ByteBuffer.allocate(BIAS_SHORTS * 2), uniformBuf,
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        assertEquals(-4, FerrumNative.biomeSnapshot(biomesBuf, biasBuf, ByteBuffer.allocate(BIOME_CELLS),
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));

        assertEquals(-5, FerrumNative.biomeSnapshot(
                ByteBuffer.allocateDirect(BIOME_CELLS * 2 - 2).order(ByteOrder.nativeOrder()),
                biasBuf, uniformBuf, 0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        assertEquals(-5, FerrumNative.biomeSnapshot(biomesBuf,
                ByteBuffer.allocateDirect(BIAS_SHORTS * 2 - 2).order(ByteOrder.nativeOrder()),
                uniformBuf, 0, 0, 0, 16, 16, 16, 31, 35, 31, 0));
        assertEquals(-5, FerrumNative.biomeSnapshot(biomesBuf, biasBuf,
                ByteBuffer.allocateDirect(BIOME_CELLS - 1).order(ByteOrder.nativeOrder()),
                0, 0, 0, 16, 16, 16, 31, 35, 31, 0));

        ByteBuffer paletteBuf = ByteBuffer.allocateDirect(2 * 4).order(ByteOrder.nativeOrder());
        IntBuffer paletteView = paletteBuf.asIntBuffer();
        paletteView.put(0, 0xFF112233);
        paletteView.put(1, 0xFF445566);
        ByteBuffer outBuf = ByteBuffer.allocateDirect(cells * 4).order(ByteOrder.nativeOrder());
        assertEquals(-4, FerrumNative.biomeFillSlice(0, paletteBuf, outBuf));
        assertEquals(-1, FerrumNative.biomeFillSlice(0, ByteBuffer.allocate(8), outBuf));
        assertEquals(-2, FerrumNative.biomeFillSlice(0, paletteBuf, ByteBuffer.allocate(cells * 4)));

        Biome[] palette = {normalBiome(60), normalBiome(61)};
        assertTrue(snapshot(new Object(), 200, entries(palette, 66), uniform(false), bias(67), 0));

        assertEquals(-3, FerrumNative.biomeFillSlice(0,
                ByteBuffer.allocateDirect(2).order(ByteOrder.nativeOrder()), outBuf));
        assertEquals(-3, FerrumNative.biomeFillSlice(0, paletteBuf,
                ByteBuffer.allocateDirect(2).order(ByteOrder.nativeOrder())));
        assertEquals(-14, FerrumNative.biomeFillSlice(-1, paletteBuf, outBuf));
        assertEquals(-14, FerrumNative.biomeFillSlice(20, paletteBuf, outBuf));
        assertEquals(-11, FerrumNative.biomeFillSlice(0, paletteBuf,
                ByteBuffer.allocateDirect((cells - 1) * 4).order(ByteOrder.nativeOrder())));
        ByteBuffer onePalette = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
        onePalette.asIntBuffer().put(0, 0xFF010203);
        assertEquals(-13, FerrumNative.biomeFillSlice(0, onePalette, outBuf));

        assertEquals(cells, FerrumNative.biomeFillSlice(0, paletteBuf, outBuf));
        assertEquals(cells, FerrumNative.biomeFillSlice(0, paletteBuf, outBuf));
        outBuf.position(0);
        IntBuffer ints = outBuf.asIntBuffer();
        LevelBiomeSlice slice = slice(entries(palette, 66), uniform(false), bias(67), 0, 0, 0);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                Biome biome = slice.getBiome(16 + x, 16, 16 + z).value();
                int expectedColor = (biome == palette[0]) ? 0xFF112233 : 0xFF445566;
                assertEquals(expectedColor, ints.get(z * 16 + x));
            }
        }
        assertEquals(cells, FerrumNative.biomeFillSlice(7, paletteBuf, outBuf));
    }
}

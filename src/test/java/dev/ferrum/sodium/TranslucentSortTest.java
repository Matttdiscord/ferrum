package dev.ferrum.sodium;

import dev.ferrum.nativebridge.FerrumNative;
import dev.ferrum.nativebridge.NativeLoader;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.data.DynamicTopoData;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.data.TranslucentData;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.quad.TQuad;
import net.caffeinemc.mods.sodium.client.util.sorting.RadixSort;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class TranslucentSortTest {

    @BeforeAll
    static void loadNative() {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), NativeLoader.failure());
    }

    @BeforeEach
    void resetStats() {
        SodiumStats.reset();
    }

    private static Vector3fc[] randomCentroids(int count, long seed, boolean withTies) {
        Random random = new Random(seed);
        Vector3fc[] centroids = new Vector3fc[count];
        for (int i = 0; i < count; i++) {
            if (withTies && i % 5 == 0 && i > 0) {
                centroids[i] = centroids[i - 1];
            } else {
                centroids[i] = new Vector3f(
                        (random.nextFloat() - 0.5f) * 32f,
                        (random.nextFloat() - 0.5f) * 32f,
                        (random.nextFloat() - 0.5f) * 32f);
            }
        }
        return centroids;
    }

    private static Vector3fc[] referenceJavaSort(Vector3fc[] centroids, Vector3fc camera, int[] sortedIndices) {
        int count = centroids.length;
        int[] keys = new int[count];
        int[] indices = new int[count];
        for (int i = 0; i < count; i++) {
            keys[i] = Float.floatToRawIntBits(centroids[i].distanceSquared(camera)) ^ -1;
            indices[i] = i;
        }
        RadixSort.sortIndirect(indices, keys, false);
        System.arraycopy(indices, 0, sortedIndices, 0, count);
        return centroids;
    }

    private static ByteBuffer directInts(int capacity) {
        return ByteBuffer.allocateDirect(capacity * 4).order(ByteOrder.nativeOrder());
    }

    private static ByteBuffer centroidBuffer(Vector3fc[] centroids) {
        ByteBuffer buf = ByteBuffer.allocateDirect(centroids.length * 12).order(ByteOrder.nativeOrder());
        for (Vector3fc c : centroids) {
            buf.putFloat(c.x()).putFloat(c.y()).putFloat(c.z());
        }
        buf.position(0);
        return buf;
    }

    @Test
    void trySortMatchesRealSodiumRadixSortAndIndexLayout() {
        Vector3f camera = new Vector3f(3.25f, -7.5f, 11.75f);
        int[] counts = {81, 82, 100, 257, 1000};
        for (int count : counts) {
            Vector3fc[] centroids = randomCentroids(count, 0xC0FFEE + count, true);
            int[] sorted = new int[count];
            referenceJavaSort(centroids, camera, sorted);

            ByteBuffer indexBuf = directInts(count * 6);
            IntBuffer index = indexBuf.asIntBuffer();
            boolean used = SodiumBridge.trySort(index, centroids, null, camera);
            assertTrue(used, "native sort should handle " + count + " quads");

            int pos = 0;
            for (int quad : sorted) {
                int base = quad * 4;
                int[] pattern = {base, base + 1, base + 2, base + 2, base + 3, base};
                for (int p = 0; p < 6; p++) {
                    assertEquals(pattern[p], index.get(pos++), "count=" + count + " pos=" + pos);
                }
            }
            SodiumStats.Snapshot stats = SodiumStats.snapshot();
            assertEquals(1, stats.sortNativeCount());
            assertEquals(count, stats.sortQuads());
            assertEquals(0, stats.sortFallbacks());
            assertEquals(0, stats.sortMismatches());
            SodiumStats.reset();
        }
    }

    @Test
    void nativeSortMatchesTheRealSodiumDistanceSortDirectMethod() throws Exception {
        Method direct = DynamicTopoData.class.getDeclaredMethod(
                "distanceSortDirect", IntBuffer.class, Vector3fc[].class, TQuad[].class, Vector3fc.class);
        direct.setAccessible(true);
        Vector3f camera = new Vector3f(-2.5f, 7.25f, 0.75f);
        for (int count : new int[]{81, 137, 512}) {
            Vector3fc[] centroids = randomCentroids(count, 0xD15EA5E + count, true);
            ByteBuffer javaBuf = directInts(count * 6);
            IntBuffer javaIndex = javaBuf.asIntBuffer();
            direct.invoke(null, javaIndex, centroids, null, camera);

            ByteBuffer nativeBuf = directInts(count * 6);
            IntBuffer nativeIndex = nativeBuf.asIntBuffer();
            assertTrue(SodiumBridge.trySort(nativeIndex, centroids, null, camera),
                    "native sort should handle " + count + " quads");
            for (int i = 0; i < count * 6; i++) {
                assertEquals(javaIndex.get(i), nativeIndex.get(i),
                        "count=" + count + " index=" + i);
            }
            SodiumStats.reset();
        }
    }

    @Test
    void centroidCacheDetectsNewSectionsAndReusesSameArray() {
        Vector3f camera = new Vector3f(1.5f, -2.5f, 3.5f);
        int count = 137;
        Vector3fc[] first = randomCentroids(count, 0xAAA, true);
        Vector3fc[] second = randomCentroids(count, 0xBBB, true);
        for (Vector3fc[] centroids : new Vector3fc[][]{first, first, second, first, second}) {
            int[] expected = new int[count];
            referenceJavaSort(centroids, camera, expected);
            IntBuffer index = directInts(count * 6).asIntBuffer();
            assertTrue(SodiumBridge.trySort(index, centroids, null, camera));
            int pos = 0;
            for (int quad : expected) {
                int base = quad * 4;
                int[] pattern = {base, base + 1, base + 2, base + 2, base + 3, base};
                for (int p = 0; p < 6; p++) {
                    assertEquals(pattern[p], index.get(pos++));
                }
            }
        }
        SodiumStats.reset();
    }

    @Test
    void trySortThresholdLeavesBufferUntouchedAndSkipsTiming() {
        Vector3f camera = new Vector3f(1, 2, 3);
        int[] counts = {0, 1, 2, 79, 80};
        for (int count : counts) {
            Vector3fc[] centroids = randomCentroids(count, 7 + count, false);
            int[] data = new int[Math.max(1, count * 6)];
            java.util.Arrays.fill(data, 12345);
            IntBuffer index = IntBuffer.wrap(data);
            assertFalse(SodiumBridge.trySort(index, centroids, null, camera), "count=" + count);
            for (int v : data) {
                assertEquals(12345, v, "buffer modified for count=" + count);
            }
        }
        SodiumStats.Snapshot stats = SodiumStats.snapshot();
        assertEquals(0, stats.sortNativeCount());
        assertEquals(0, stats.sortFallbacks());
        assertFalse(SodiumBridge.trySort(IntBuffer.allocate(1), null, null, camera));
    }

    @Test
    void trySortHandlesNullElementsAsFailureForCallerFallback() {
        Vector3f camera = new Vector3f(0, 0, 0);
        Vector3fc[] centroids = randomCentroids(81, 9, false);
        centroids[40] = null;
        assertThrows(RuntimeException.class,
                () -> SodiumBridge.trySort(IntBuffer.allocate(81 * 6), centroids, null, camera));
        assertEquals(0, SodiumStats.snapshot().sortNativeCount());
    }

    @Test
    void verifySortComparesAgainstPermissionIndexBaseAndCountsMismatches() {
        Vector3f camera = new Vector3f(-4, 9, 2);
        int count = 137;
        Vector3fc[] centroids = randomCentroids(count, 0x5151, true);
        int[] sorted = new int[count];
        referenceJavaSort(centroids, camera, sorted);

        int prefix = 5;
        int capacity = prefix + count * 6 + 3;
        int[] data = new int[capacity];
        java.util.Arrays.fill(data, -777);
        IntBuffer index = IntBuffer.wrap(data);
        index.position(prefix);
        for (int i = 0; i < prefix; i++) {
            index.put(i, -(i + 1));
        }
        SodiumBridge.beginSortVerifyTimer(index);
        for (int quad : sorted) {
            TranslucentData.writeQuadVertexIndexes(index, quad);
        }

        assertTrue(SodiumBridge.verifySort(index, centroids, null, camera, 1000L, 500L));
        SodiumStats.Snapshot stats = SodiumStats.snapshot();
        assertEquals(1, stats.sortVerifyCount());
        assertEquals(0, stats.sortMismatches());
        assertEquals(1, stats.sortNativeCount());
        assertEquals(count, stats.sortQuads());
        assertEquals(0, stats.sortFallbacks());
        assertEquals(-1, index.get(0));
        assertEquals(prefix + count * 6, index.position());

        int corruptedPos = prefix + 17;
        int original = index.get(corruptedPos);
        index.put(corruptedPos, original ^ 0x55);
        assertTrue(SodiumBridge.verifySort(index, centroids, null, camera, 1000L, 500L));
        stats = SodiumStats.snapshot();
        assertEquals(2, stats.sortVerifyCount());
        assertEquals(1, stats.sortMismatches());
        assertEquals(original ^ 0x55, index.get(corruptedPos));

        int[] smallData = new int[81 * 6];
        java.util.Arrays.fill(smallData, 42);
        IntBuffer small = IntBuffer.wrap(smallData);
        assertFalse(SodiumBridge.verifySort(small, randomCentroids(80, 1, false), null, camera, 1, 1));
        assertEquals(2, SodiumStats.snapshot().sortVerifyCount());
    }

    @Test
    void verifySortWorksWithNullCentroidsCountZero() {
        assertFalse(SodiumBridge.verifySort(IntBuffer.allocate(1), null, null, new Vector3f(), 1L, 1L));
    }

    @Test
    void nativeTranslucentSortDirectErrors() {
        Vector3f camera = new Vector3f(0, 0, 0);
        ByteBuffer centroids = centroidBuffer(randomCentroids(100, 3, true));
        ByteBuffer out = directInts(100);
        assertEquals(0, FerrumNative.translucentSort(centroids, 0, 0, 0, 0, out));
        assertEquals(-2, FerrumNative.translucentSort(centroids, 1, 0, 0, 0, out));
        assertEquals(-2, FerrumNative.translucentSort(centroids, 80, 0, 0, 0, out));
        assertEquals(-3, FerrumNative.translucentSort(centroids, 81, 0, 0, 0, directInts(80)));
        assertEquals(-3, FerrumNative.translucentSort(centroidBuffer(randomCentroids(10, 1, false)),
                81, 0, 0, 0, out));
        assertEquals(-1, FerrumNative.translucentSort(ByteBuffer.allocate(12), 81, 0, 0, 0, out));
        assertEquals(-2, FerrumNative.translucentSort(centroids, 81, 0, 0, 0, ByteBuffer.allocate(100 * 4)));
        assertEquals(-3, FerrumNative.translucentSort(centroids, 200, 0, 0, 0, directInts(200)));
        assertEquals(81, FerrumNative.translucentSort(centroids, 81, camera.x(), camera.y(), camera.z(), out));
    }
}

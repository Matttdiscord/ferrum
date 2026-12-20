package dev.ferrum.sodium;

import dev.ferrum.nativebridge.FerrumNative;
import dev.ferrum.nativebridge.NativeLoader;
import net.caffeinemc.mods.sodium.client.util.color.BoxBlur;
import net.caffeinemc.mods.sodium.client.util.sorting.RadixSort;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SmokeTest {
    @Test
    void nativeLoadsAndBasicSodiumClassesResolve() {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), "native load failed: " + NativeLoader.failure());
        assertFalse(NativeLoader.version().isBlank());
        assertTrue(NativeLoader.libraryPath().contains("ferrum_native"),
                "library path was " + NativeLoader.libraryPath());
        assertEquals(NativeLoader.version(), FerrumNative.nativeVersion());
        Vector3f v = new Vector3f(1, 2, 3);
        assertEquals(14.0f, v.distanceSquared(new Vector3f(0, 0, 0)));
        assertNotNull(BoxBlur.ColorBuffer.class);
        int[] keys = {5, 3, 1, 4};
        int[] values = {0, 1, 2, 3};
        RadixSort.sortIndirect(values, keys, false);
        assertArrayEquals(new int[]{2, 1, 3, 0}, values);
    }
}

package dev.ferrum.nativebridge;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class NativeLoaderTest {

    private static Set<String> ferrumTempEntries() throws Exception {
        Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
        Set<String> names = new HashSet<>();
        try (Stream<Path> stream = Files.list(tmp)) {
            stream.map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith("ferrum-native"))
                    .forEach(names::add);
        }
        return names;
    }

    @AfterEach
    void restoreLoadedLibrary() {
        NativeLoader.resetForTests();
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), "native library should reload after test: " + NativeLoader.failure());
    }

    @Test
    void loadsBundledLibraryAndMetadata() {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), NativeLoader.failure());
        assertFalse(NativeLoader.version().isBlank());
        assertEquals(FerrumNative.nativeVersion(), NativeLoader.version());
        assertTrue(NativeLoader.version().contains("0.0.1-beta"));
        String expectedPlatform = NativeLoader.platformFor(
                System.getProperty("os.name"), System.getProperty("os.arch"));
        assertEquals(expectedPlatform, NativeLoader.platform());
        assertTrue(NativeLoader.libraryPath().endsWith(
                NativeLoader.libraryNameFor(System.getProperty("os.name"))),
                "library path was " + NativeLoader.libraryPath());
        assertEquals("", NativeLoader.failure());
    }

    @Test
    void loadIsIdempotent() {
        NativeLoader.load();
        String path = NativeLoader.libraryPath();
        String version = NativeLoader.version();
        NativeLoader.load();
        NativeLoader.load();
        assertEquals(path, NativeLoader.libraryPath());
        assertEquals(version, NativeLoader.version());
        assertTrue(NativeLoader.isLoaded());
    }

    @Test
    void missingResourceReportsFailureAndFallsBack() {
        NativeLoader.resetForTests();
        NativeLoader.setResourceForTests("/native/does-not-exist/libferrum_native.so");
        NativeLoader.load();
        assertFalse(NativeLoader.isLoaded());
        assertEquals("unavailable", NativeLoader.version());
        assertEquals("", NativeLoader.libraryPath());
        assertTrue(NativeLoader.failure().contains("library not found in jar: /native/does-not-exist/libferrum_native.so"),
                "failure was: " + NativeLoader.failure());
    }

    @Test
    void invalidNativeFileFailsAndCleansTempDirectory() throws Exception {
        NativeLoader.resetForTests();
        Set<String> before = ferrumTempEntries();
        NativeLoader.setResourceForTests("/ferrum.mixins.json");
        NativeLoader.load();
        assertFalse(NativeLoader.isLoaded());
        assertEquals("unavailable", NativeLoader.version());
        assertEquals("", NativeLoader.libraryPath());
        assertNotNull(NativeLoader.failure());
        assertFalse(NativeLoader.failure().isBlank());
        Set<String> after = ferrumTempEntries();
        after.removeAll(before);
        assertTrue(after.isEmpty(), "failed extraction left temp entries behind: " + after);
    }

    @Test
    void platformAndLibraryNamesMatchEverySupportedTarget() {
        assertEquals("linux-x86_64", NativeLoader.platformFor("Linux", "amd64"));
        assertEquals("linux-aarch64", NativeLoader.platformFor("Linux", "aarch64"));
        assertEquals("windows-x86_64", NativeLoader.platformFor("Windows 11", "amd64"));
        assertEquals("macos-x86_64", NativeLoader.platformFor("Mac OS X", "x86_64"));
        assertEquals("macos-aarch64", NativeLoader.platformFor("Darwin", "arm64"));
        assertEquals("linux", NativeLoader.osName("Linux"));
        assertEquals("windows", NativeLoader.osName("Windows 10"));
        assertEquals("macos", NativeLoader.osName("Mac OS X"));
        assertEquals("linux", NativeLoader.osName("FreeBSD"));
        assertEquals("x86_64", NativeLoader.archName("x86_64"));
        assertEquals("aarch64", NativeLoader.archName("aarch64"));
        assertEquals("riscv64", NativeLoader.archName("riscv64"));
        assertEquals("ferrum_native.dll", NativeLoader.libraryNameFor("Windows 11"));
        assertEquals("libferrum_native.dylib", NativeLoader.libraryNameFor("Mac OS X"));
        assertEquals("libferrum_native.so", NativeLoader.libraryNameFor("Linux"));
    }
}

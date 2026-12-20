package dev.ferrum.nativebridge;

import dev.ferrum.FerrumClient;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

public final class NativeLoader {
    private static boolean loaded = false;
    private static String version = "unavailable";
    private static String libraryPath = "";
    private static String failure = "not attempted";
    private static String platform = "unknown";
    private static volatile String resourceOverrideForTests;

    private NativeLoader() {
    }

    public static synchronized void load() {
        if (loaded) {
            return;
        }

        String os = osName(System.getProperty("os.name", ""));
        String arch = archName(System.getProperty("os.arch", ""));
        platform = os + "-" + arch;
        String libName = libraryName(os);
        String override = resourceOverrideForTests;
        String resource = override != null ? override : "/native/" + platform + "/" + libName;

        Path tempDir = null;
        Path lib = null;
        boolean success = false;
        try (InputStream in = NativeLoader.class.getResourceAsStream(resource)) {
            if (in == null) {
                failure = "library not found in jar: " + resource;
                FerrumClient.LOGGER.warn("[Ferrum] {}", failure);
                return;
            }

            tempDir = Files.createTempDirectory("ferrum-native");
            lib = tempDir.resolve(libName);
            Files.copy(in, lib, StandardCopyOption.REPLACE_EXISTING);

            System.load(lib.toAbsolutePath().toString());

            String loadedVersion = FerrumNative.nativeVersion();

            tempDir.toFile().deleteOnExit();
            lib.toFile().deleteOnExit();

            version = loadedVersion;
            libraryPath = lib.toString();
            loaded = true;
            failure = "";
            success = true;
            FerrumClient.LOGGER.info("[Ferrum] Native loaded: {} ({})", version, libraryPath);
        } catch (Throwable t) {
            failure = t.getClass().getSimpleName() + ": " + t.getMessage();
            FerrumClient.LOGGER.error("[Ferrum] Native library failed to load, falling back to Java", t);
        } finally {
            if (!success) {
                deleteQuietly(lib);
                deleteQuietly(tempDir);
            }
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (Throwable ignored) {
        }
    }

    static String osName(String rawOsName) {
        String os = rawOsName == null ? "" : rawOsName.toLowerCase(Locale.ROOT);
        if (os.contains("mac") || os.contains("darwin")) {
            return "macos";
        }
        if (os.contains("win")) {
            return "windows";
        }
        return "linux";
    }

    static String archName(String rawArch) {
        String arch = rawArch == null ? "" : rawArch.toLowerCase(Locale.ROOT);
        if (arch.equals("amd64") || arch.equals("x86_64")) {
            return "x86_64";
        }
        if (arch.equals("aarch64") || arch.equals("arm64")) {
            return "aarch64";
        }
        return arch;
    }

    static String platformFor(String rawOsName, String rawArch) {
        return osName(rawOsName) + "-" + archName(rawArch);
    }

    static String libraryName(String os) {
        return switch (os) {
            case "windows" -> "ferrum_native.dll";
            case "macos" -> "libferrum_native.dylib";
            default -> "libferrum_native.so";
        };
    }

    static String libraryNameFor(String rawOsName) {
        return libraryName(osName(rawOsName));
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static String version() {
        return version;
    }

    public static String libraryPath() {
        return libraryPath;
    }

    public static String failure() {
        return failure;
    }

    public static String platform() {
        return platform;
    }

    static synchronized void resetForTests() {
        loaded = false;
        version = "unavailable";
        libraryPath = "";
        failure = "not attempted";
        platform = "unknown";
        resourceOverrideForTests = null;
    }

    static void setResourceForTests(String resource) {
        resourceOverrideForTests = resource;
    }
}

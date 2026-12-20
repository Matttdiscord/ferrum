package dev.ferrum.sodium;

import dev.ferrum.FerrumClient;
import dev.ferrum.nativebridge.NativeLoader;
import net.fabricmc.loader.api.FabricLoader;

public final class SodiumIntegration {
    private static volatile Boolean presentOverride;
    private static volatile Boolean detectedPresent;
    private static volatile String versionOverride;
    private static volatile Boolean compatibilityOverride;
    private static volatile String detectedVersion;

    private static volatile boolean verifyEnabled = false;
    private static volatile boolean colorBroken = false;
    private static volatile boolean sortBroken = false;
    private static volatile boolean lightBroken = false;

    private SodiumIntegration() {
    }

    public static boolean present() {
        Boolean override = presentOverride;
        if (override != null) {
            return override;
        }
        Boolean detected = detectedPresent;
        if (detected != null) {
            return detected;
        }
        synchronized (SodiumIntegration.class) {
            detected = detectedPresent;
            if (detected == null) {
                boolean value;
                try {
                    value = FabricLoader.getInstance().isModLoaded("sodium");
                } catch (Throwable t) {
                    value = false;
                }
                detectedPresent = detected = value;
            }
            return detected;
        }
    }

    public static String version() {
        String override = versionOverride;
        if (override != null) {
            return override;
        }
        String cached = detectedVersion;
        if (cached != null) {
            return cached;
        }
        String detected;
        try {
            detected = FabricLoader.getInstance().getModContainer("sodium")
                    .map(container -> container.getMetadata().getVersion().getFriendlyString())
                    .orElse("unknown");
        } catch (Throwable t) {
            detected = "unknown";
        }
        detectedVersion = detected;
        return detected;
    }

    public static boolean compatible() {
        Boolean override = compatibilityOverride;
        if (override != null) {
            return override;
        }
        return present() && SodiumCompatibility.isSupported(version());
    }

    private static boolean nativeAvailable() {
        return present() && compatible() && NativeLoader.isLoaded();
    }

    public static boolean verifyEnabled() {
        return verifyEnabled;
    }

    public static void setVerifyEnabled(boolean enabled) {
        verifyEnabled = enabled;
    }

    public static boolean colorReady() {
        return nativeAvailable() && !colorBroken;
    }

    public static boolean sortReady() {
        return nativeAvailable() && !sortBroken;
    }

    public static boolean lightReady() {
        return nativeAvailable() && !lightBroken;
    }

    public static boolean colorBroken() {
        return colorBroken;
    }

    public static boolean sortBroken() {
        return sortBroken;
    }

    public static boolean lightBroken() {
        return lightBroken;
    }

    public static void disableColor(Throwable cause) {
        if (!colorBroken) {
            colorBroken = true;
            FerrumClient.LOGGER.error("[Ferrum] Sodium color bridge failed; falling back to Sodium's Java path", cause);
        }
    }

    public static void disableSort(Throwable cause) {
        if (!sortBroken) {
            sortBroken = true;
            FerrumClient.LOGGER.error("[Ferrum] Sodium sort bridge failed; falling back to Sodium's Java path", cause);
        }
    }

    public static void disableLight(Throwable cause) {
        if (!lightBroken) {
            lightBroken = true;
            FerrumClient.LOGGER.error("[Ferrum] Sodium light bridge failed; falling back to Sodium's Java path", cause);
        }
    }

    static void setPresentForTests(Boolean present) {
        presentOverride = present;
        compatibilityOverride = present;
        if (Boolean.FALSE.equals(present)) {
            versionOverride = null;
        }
    }

    static void setCompatibleForTests(Boolean compatible) {
        compatibilityOverride = compatible;
    }

    static void setVersionForTests(String version) {
        versionOverride = version;
        detectedVersion = null;
    }

    static void resetForTests() {
        verifyEnabled = false;
        colorBroken = false;
        sortBroken = false;
        lightBroken = false;
        detectedPresent = null;
        presentOverride = null;
        versionOverride = null;
        compatibilityOverride = null;
        detectedVersion = null;
    }
}

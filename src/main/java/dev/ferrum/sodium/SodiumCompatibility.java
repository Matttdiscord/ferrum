package dev.ferrum.sodium;

public final class SodiumCompatibility {
    public static final String REQUIRED_SODIUM_VERSION = "0.8.15";
    public static final String REQUIRED_MINECRAFT_VERSION = "1.21.11";

    private SodiumCompatibility() {
    }

    public static boolean isSupported(String version) {
        if (version == null) {
            return false;
        }
        String value = version.trim();
        if (value.isEmpty()) {
            return false;
        }
        int metadata = value.indexOf('+');
        String core = metadata < 0 ? value : value.substring(0, metadata);
        if (!REQUIRED_SODIUM_VERSION.equals(core)) {
            return false;
        }
        if (metadata < 0) {
            return true;
        }
        String build = value.substring(metadata + 1);
        if (build.isEmpty()) {
            return false;
        }
        String mc = "mc" + REQUIRED_MINECRAFT_VERSION;
        return build.equals(mc) || build.startsWith(mc + "-") || build.startsWith(mc + "+");
    }
}

package dev.ferrum.menu;

import dev.ferrum.cubic.CubicReplacement;
import dev.ferrum.nativebridge.NativeLoader;
import dev.ferrum.sodium.SodiumIntegration;
import dev.ferrum.sodium.SodiumStats;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MenuStatus {
    private MenuStatus() {
    }

    public static List<String> lines() {
        List<String> lines = new ArrayList<>();

        if (NativeLoader.isLoaded()) {
            lines.add("Rust: " + NativeLoader.version() + " (" + NativeLoader.platform() + ")");
        } else {
            lines.add("Rust: unavailable (" + NativeLoader.failure() + ")");
        }

        if (!SodiumIntegration.present()) {
            lines.add("Sodium: not installed");
        } else if (!SodiumIntegration.compatible()) {
            lines.add("Sodium: " + SodiumIntegration.version() + " (unsupported)");
        } else {
            lines.add("Sodium: " + SodiumIntegration.version());
            lines.add("Kernels: color " + state(SodiumIntegration.colorReady(), SodiumIntegration.colorBroken())
                    + ", sort " + state(SodiumIntegration.sortReady(), SodiumIntegration.sortBroken())
                    + ", light " + state(SodiumIntegration.lightReady(), SodiumIntegration.lightBroken()));
            lines.add("Verify: " + (SodiumIntegration.verifyEnabled() ? "on" : "off"));
            SodiumStats.Snapshot stats = SodiumStats.snapshot();
            lines.add(String.format(Locale.ROOT, "Color: %d slices, %d fallbacks, %d mismatches",
                    stats.colorNativeCount(), stats.colorFallbacks(), stats.colorMismatches()));
            lines.add(String.format(Locale.ROOT, "Light: %d faces, %d fallbacks, %d mismatches",
                    stats.lightNativeCount(), stats.lightFallbacks(), stats.lightMismatches()));
            lines.add(String.format(Locale.ROOT, "Sort: %d calls, %.0f quads avg, %d fallbacks, %d mismatches",
                    stats.sortNativeCount(), stats.sortQuadsPerCall(),
                    stats.sortFallbacks(), stats.sortMismatches()));
        }

        CubicReplacement.Snapshot cubic = CubicReplacement.snapshot();
        lines.add(String.format(Locale.ROOT, "Cubic: %s, %d sections, %d fallbacks",
                cubic.enabled() ? "on" : "off", cubic.sections(), cubic.fallbacks()));
        return lines;
    }

    private static String state(boolean ready, boolean broken) {
        if (broken) {
            return "fallback";
        }
        return ready ? "native" : "Java";
    }
}

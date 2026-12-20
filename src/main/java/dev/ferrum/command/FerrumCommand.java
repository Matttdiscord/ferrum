package dev.ferrum.command;

import com.mojang.brigadier.CommandDispatcher;
import dev.ferrum.FerrumClient;
import dev.ferrum.cubic.CubicReplacement;
import dev.ferrum.nativebridge.NativeLoader;
import dev.ferrum.sodium.SodiumCompatibility;
import dev.ferrum.sodium.SodiumIntegration;
import dev.ferrum.sodium.SodiumStats;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Locale;

public final class FerrumCommand {
    private FerrumCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommandManager.literal("ferrum")
                .executes(ctx -> status(ctx.getSource()))
                .then(ClientCommandManager.literal("status")
                        .executes(ctx -> status(ctx.getSource())))
                .then(ClientCommandManager.literal("sodium")
                        .executes(ctx -> sodiumStatus(ctx.getSource()))
                        .then(ClientCommandManager.literal("reset")
                                .executes(ctx -> sodiumReset(ctx.getSource())))
                        .then(ClientCommandManager.literal("verify")
                                .executes(ctx -> sodiumVerifyStatus(ctx.getSource()))
                                .then(ClientCommandManager.literal("on")
                                        .executes(ctx -> sodiumVerify(ctx.getSource(), true)))
                                .then(ClientCommandManager.literal("off")
                                        .executes(ctx -> sodiumVerify(ctx.getSource(), false)))))
                .then(ClientCommandManager.literal("cubic")
                        .executes(ctx -> cubicStatus(ctx.getSource()))
                        .then(ClientCommandManager.literal("status")
                                .executes(ctx -> cubicStatus(ctx.getSource())))
                        .then(ClientCommandManager.literal("on")
                                .executes(ctx -> cubicToggle(ctx.getSource(), true)))
                        .then(ClientCommandManager.literal("off")
                                .executes(ctx -> cubicToggle(ctx.getSource(), false)))
                        .then(ClientCommandManager.literal("reset")
                                .executes(ctx -> cubicReset(ctx.getSource())))));
    }

    private static int status(FabricClientCommandSource source) {
        source.sendFeedback(Text.literal("[Ferrum] version " + FerrumClient.version()).formatted(Formatting.GOLD));

        if (NativeLoader.isLoaded()) {
            source.sendFeedback(Text.literal("Rust: " + NativeLoader.version()).formatted(Formatting.GREEN));
            source.sendFeedback(Text.literal("Platform: " + NativeLoader.platform()).formatted(Formatting.GRAY));
            source.sendFeedback(Text.literal("Library: " + NativeLoader.libraryPath()).formatted(Formatting.DARK_GRAY));
        } else {
            source.sendFeedback(Text.literal("Rust unavailable: " + NativeLoader.failure())
                    .formatted(Formatting.RED));
            source.sendFeedback(Text.literal("The mod keeps running in Java-only mode.").formatted(Formatting.GRAY));
        }

        if (SodiumIntegration.present() && !SodiumIntegration.compatible()) {
            source.sendFeedback(Text.literal("Sodium companion: incompatible Sodium "
                    + SodiumIntegration.version() + " (requires "
                    + SodiumCompatibility.REQUIRED_SODIUM_VERSION + " for Minecraft "
                    + SodiumCompatibility.REQUIRED_MINECRAFT_VERSION
                    + "); mixins disabled.").formatted(Formatting.YELLOW));
        } else if (SodiumIntegration.present()) {
            source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                    "Sodium companion: color %s, sort %s, light %s%s",
                    featureState(SodiumIntegration.colorReady(), SodiumIntegration.colorBroken()),
                    featureState(SodiumIntegration.sortReady(), SodiumIntegration.sortBroken()),
                    featureState(SodiumIntegration.lightReady(), SodiumIntegration.lightBroken()),
                    SodiumIntegration.verifyEnabled() ? ", verify ON" : "")).formatted(Formatting.AQUA));
        } else {
            source.sendFeedback(Text.literal("Sodium companion: Sodium not installed.").formatted(Formatting.GRAY));
        }
        return 1;
    }

    private static String featureState(boolean ready, boolean broken) {
        if (broken) {
            return "broken (Java fallback)";
        }
        return ready ? "native (auto)" : "unavailable (Java)";
    }

    private static int sodiumStatus(FabricClientCommandSource source) {
        source.sendFeedback(Text.literal("[Ferrum] Sodium companion").formatted(Formatting.GOLD));

        if (!SodiumIntegration.present()) {
            source.sendFeedback(Text.literal("Sodium is not installed. Ferrum runs standalone.")
                    .formatted(Formatting.GRAY));
            source.sendFeedback(Text.literal("Install Sodium 0.8.x for 1.21.11 to enable the companion kernels.")
                    .formatted(Formatting.GRAY));
            return 1;
        }

        if (!SodiumIntegration.compatible()) {
            source.sendFeedback(Text.literal("Sodium detected (" + SodiumIntegration.version()
                    + "), but this Ferrum build supports "
                    + SodiumCompatibility.REQUIRED_SODIUM_VERSION
                    + " for Minecraft "
                    + SodiumCompatibility.REQUIRED_MINECRAFT_VERSION + ".")
                    .formatted(Formatting.YELLOW));
            source.sendFeedback(Text.literal("Companion mixins are disabled; Sodium's Java paths are used unchanged.")
                    .formatted(Formatting.GRAY));
            return 1;
        }

        if (!NativeLoader.isLoaded()) {
            source.sendFeedback(Text.literal("Sodium detected, but the Rust library is unavailable.")
                    .formatted(Formatting.RED));
            source.sendFeedback(Text.literal("Sodium's Java paths are used unchanged.").formatted(Formatting.GRAY));
            return 1;
        }

        source.sendFeedback(Text.literal("Sodium detected: yes (" + SodiumIntegration.version()
                + ", companion mixins active)").formatted(Formatting.GREEN));
        source.sendFeedback(Text.literal("Color kernel: "
                + featureState(SodiumIntegration.colorReady(), SodiumIntegration.colorBroken())
                + " | Sort kernel: "
                + featureState(SodiumIntegration.sortReady(), SodiumIntegration.sortBroken())
                + " | Light kernel: "
                + featureState(SodiumIntegration.lightReady(), SodiumIntegration.lightBroken()))
                .formatted(Formatting.GRAY));
        source.sendFeedback(Text.literal("Verify mode: " + (SodiumIntegration.verifyEnabled()
                ? "ON (Java + Rust run and are compared; slower)"
                : "off")).formatted(SodiumIntegration.verifyEnabled() ? Formatting.YELLOW : Formatting.GRAY));

        SodiumStats.Snapshot snapshot = SodiumStats.snapshot();

        if (snapshot.colorNativeCount() == 0) {
            source.sendFeedback(Text.literal("Color: no slices processed yet. Walk around to load chunks.")
                    .formatted(Formatting.GRAY));
        } else {
            source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                    "Color: %d native slices (%.3f ms wall, %.3f ms CPU avg)",
                    snapshot.colorNativeCount(), snapshot.colorNativeWallMs(), snapshot.colorNativeCpuMs()))
                    .formatted(Formatting.GREEN));
            if (snapshot.colorVerifyCount() > 0) {
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "  Java reference: %.3f ms wall, %.3f ms CPU avg over %d verified slices",
                        snapshot.colorJavaWallMs(), snapshot.colorJavaCpuMs(), snapshot.colorVerifyCount()))
                        .formatted(Formatting.GRAY));
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "  Native verify: %.3f ms wall, %.3f ms CPU avg (kernel + JNI only)",
                        snapshot.colorVerifyNativeWallMs(), snapshot.colorVerifyNativeCpuMs()))
                        .formatted(Formatting.GRAY));
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "  Ratio (Java/native, %s, verified calls only): x%.2f | mismatches: %d",
                        snapshot.colorRatioUsesCpu() ? "CPU" : "wall",
                        snapshot.colorRatio(), snapshot.colorMismatches()))
                        .formatted(snapshot.colorMismatches() == 0 ? Formatting.GREEN : Formatting.RED));
                source.sendFeedback(Text.literal("  Ratio scope: native verify excludes result copyback and comparison; "
                        + "Java covers the full updateColorBuffers call.").formatted(Formatting.DARK_GRAY));
            }
            source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                    "  Fallbacks: %d | skipped (swamp/custom resolver): %d",
                    snapshot.colorFallbacks(), snapshot.colorSkipped()))
                    .formatted(Formatting.DARK_GRAY));
        }

        if (snapshot.sortNativeCount() == 0) {
            source.sendFeedback(Text.literal("Sort: no large translucent sorts yet (>80 quads per section).")
                    .formatted(Formatting.GRAY));
        } else {
            source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                    "Sort: %d sorts, %.0f quads avg (%.4f ms wall, %.4f ms CPU avg)",
                    snapshot.sortNativeCount(), snapshot.sortQuadsPerCall(),
                    snapshot.sortNativeWallMs(), snapshot.sortNativeCpuMs()))
                    .formatted(Formatting.GREEN));
            if (snapshot.sortVerifyCount() > 0) {
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "  Java reference: %.4f ms wall, %.4f ms CPU avg over %d verified sorts",
                        snapshot.sortJavaWallMs(), snapshot.sortJavaCpuMs(), snapshot.sortVerifyCount()))
                        .formatted(Formatting.GRAY));
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "  Ratio (Java/native, %s, verified calls only): x%.2f | mismatches: %d",
                        snapshot.sortRatioUsesCpu() ? "CPU" : "wall",
                        snapshot.sortRatio(), snapshot.sortMismatches()))
                        .formatted(snapshot.sortMismatches() == 0 ? Formatting.GREEN : Formatting.RED));
            }
            source.sendFeedback(Text.literal("  Fallbacks: " + snapshot.sortFallbacks())
                    .formatted(Formatting.DARK_GRAY));
        }

        if (snapshot.lightNativeCount() == 0 && snapshot.lightJavaCount() == 0
                && snapshot.lightVerifyCount() == 0) {
            source.sendFeedback(Text.literal("Light: no aligned full-face smooth-light quads yet. "
                    + "Walk around to load chunks.").formatted(Formatting.GRAY));
        } else {
            if (snapshot.lightNativeCount() > 0) {
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "Light native: %d faces (%d timed samples), avg %.1f ns wall",
                        snapshot.lightNativeCount(), snapshot.lightNativeSamples(),
                        snapshot.lightNativeWallNs()))
                        .formatted(Formatting.GREEN));
            }
            if (snapshot.lightJavaCount() > 0) {
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "Light Java baseline (verify/fallback path): %d faces (%d timed samples), avg %.1f ns wall",
                        snapshot.lightJavaCount(), snapshot.lightJavaSamples(),
                        snapshot.lightJavaWallNs()))
                        .formatted(Formatting.YELLOW));
            }
            if (snapshot.lightNativeSamples() > 0 && snapshot.lightJavaSamples() > 0) {
                source.sendFeedback(Text.literal("Light note: native and Java are sampled in different modes; "
                        + "not a direct A/B, compare separate clean runs.").formatted(Formatting.GRAY));
            }
            if (snapshot.lightVerifyCount() > 0) {
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "Light verify: %d faces checked bit-for-bit | mismatches: %d",
                        snapshot.lightVerifyCount(), snapshot.lightMismatches()))
                        .formatted(snapshot.lightMismatches() == 0 ? Formatting.GREEN : Formatting.RED));
            }
            if (snapshot.lightVerifyPairCount() > 0) {
                source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                        "Light verify A/B (same faces): %d pairs | Java %.1f ns vs native %.1f ns -> x%.2f",
                        snapshot.lightVerifyPairCount(), snapshot.lightVerifyPairJavaNs(),
                        snapshot.lightVerifyPairNativeNs(), snapshot.lightVerifyPairRatio()))
                        .formatted(Formatting.YELLOW));
                source.sendFeedback(Text.literal("  A/B scope: Java covers full calculate; native covers sample gather + JNI "
                        + "(comparison excluded).").formatted(Formatting.DARK_GRAY));
            }
            source.sendFeedback(Text.literal("  Fallbacks: " + snapshot.lightFallbacks())
                    .formatted(Formatting.DARK_GRAY));
        }
        return 1;
    }

    private static int sodiumReset(FabricClientCommandSource source) {
        SodiumStats.reset();
        source.sendFeedback(Text.literal("[Ferrum] Sodium companion stats reset.").formatted(Formatting.GOLD));
        return 1;
    }

    private static int sodiumVerifyStatus(FabricClientCommandSource source) {
        source.sendFeedback(Text.literal("[Ferrum] Verify mode: " + (SodiumIntegration.verifyEnabled()
                ? "ON (Java + Rust run and are compared; slower)"
                : "off")).formatted(SodiumIntegration.verifyEnabled() ? Formatting.YELLOW : Formatting.GRAY));
        source.sendFeedback(Text.literal("Usage: /ferrum sodium verify on|off").formatted(Formatting.GRAY));
        return 1;
    }

    private static int sodiumVerify(FabricClientCommandSource source, boolean enabled) {
        SodiumIntegration.setVerifyEnabled(enabled);
        if (enabled) {
            source.sendFeedback(Text.literal("[Ferrum] Sodium verify mode ON: Sodium's Java path runs "
                    + "and the native result is compared.").formatted(Formatting.YELLOW));
            source.sendFeedback(Text.literal("Enable it, walk around, then run /ferrum sodium to read the "
                    + "Java vs native comparison.").formatted(Formatting.GRAY));
            source.sendFeedback(Text.literal("Kernels activate automatically when the native library is loaded.")
                    .formatted(Formatting.DARK_GRAY));
        } else {
            source.sendFeedback(Text.literal("[Ferrum] Sodium verify mode OFF: native results are used directly.")
                    .formatted(Formatting.GREEN));
        }
        return 1;
    }

    private static int cubicStatus(FabricClientCommandSource source) {
        CubicReplacement.Snapshot snapshot = CubicReplacement.snapshot();
        source.sendFeedback(Text.literal("[Ferrum] Cubic block path: "
                + (snapshot.enabled() ? "ON" : "OFF"))
                .formatted(snapshot.enabled() ? Formatting.YELLOW : Formatting.GRAY));
        source.sendFeedback(Text.literal("Native kernel: "
                + (snapshot.nativeAvailable() ? "available" : "unavailable"))
                .formatted(snapshot.nativeAvailable() ? Formatting.GREEN : Formatting.RED));
        source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                "Sections: %d | replaced blocks: %d, skipped buried: %d",
                snapshot.sections(), snapshot.replacedBlocks(), snapshot.skippedBlocks()))
                .formatted(Formatting.GRAY));
        source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                "Faces: %d visible, %d culled (%.1f%%) | setup fallbacks: %d",
                snapshot.visibleFaces(), snapshot.culledFaces(),
                snapshot.culledFaceRatio() * 100.0, snapshot.fallbacks()))
                .formatted(Formatting.GRAY));
        source.sendFeedback(Text.literal(String.format(Locale.ROOT,
                "Section setup avg: %.4f ms wall, %.4f ms CPU (extraction + native mask)",
                snapshot.setupWallMs(), snapshot.setupCpuMs()))
                .formatted(Formatting.GRAY));
        if (SodiumIntegration.present()) {
            source.sendFeedback(Text.literal("Sodium is installed: Sodium bypasses vanilla SectionBuilder, "
                    + "so this path stays idle. Use a profile without Sodium to evaluate it.")
                    .formatted(Formatting.YELLOW));
        }
        source.sendFeedback(Text.literal("Scope: full opaque cubes only; opt-in and off by default.")
                .formatted(Formatting.DARK_GRAY));
        if (!snapshot.enabled()) {
            source.sendFeedback(Text.literal("Enable with /ferrum cubic on.").formatted(Formatting.DARK_GRAY));
        }
        return 1;
    }

    private static int cubicToggle(FabricClientCommandSource source, boolean enabled) {
        CubicReplacement.setEnabled(enabled);
        if (enabled) {
            source.sendFeedback(Text.literal("[Ferrum] Cubic block path ON "
                    + "(full opaque cubes only).").formatted(Formatting.YELLOW));
            if (SodiumIntegration.present()) {
                source.sendFeedback(Text.literal("Note: Sodium bypasses vanilla SectionBuilder, so this path "
                        + "will stay idle while Sodium is installed.").formatted(Formatting.YELLOW));
            }
        } else {
            source.sendFeedback(Text.literal("[Ferrum] Cubic block path OFF "
                    + "(vanilla path restored).").formatted(Formatting.GREEN));
        }
        return 1;
    }

    private static int cubicReset(FabricClientCommandSource source) {
        CubicReplacement.resetStats();
        source.sendFeedback(Text.literal("[Ferrum] Cubic replacement stats reset.").formatted(Formatting.GOLD));
        return 1;
    }
}

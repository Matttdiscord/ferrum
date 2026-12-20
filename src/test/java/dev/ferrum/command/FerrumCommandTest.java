package dev.ferrum.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import dev.ferrum.FerrumClient;
import dev.ferrum.cubic.CubicReplacement;
import dev.ferrum.nativebridge.NativeLoader;
import dev.ferrum.sodium.SodiumBridge;
import dev.ferrum.sodium.SodiumIntegration;
import dev.ferrum.sodium.SodiumStats;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FerrumCommandTest {
    private static Field bootstrapInitialized;
    private static boolean bootstrapOriginal;

    private CommandDispatcher<FabricClientCommandSource> dispatcher;
    private List<String> messages;

    @BeforeAll
    static void loadNative() throws Exception {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), NativeLoader.failure());

        Class<?> bootstrap = Class.forName("net.minecraft.Bootstrap");
        bootstrapInitialized = bootstrap.getDeclaredField("initialized");
        bootstrapInitialized.setAccessible(true);
        bootstrapOriginal = bootstrapInitialized.getBoolean(null);
        bootstrapInitialized.setBoolean(null, true);
    }

    @org.junit.jupiter.api.AfterAll
    static void restoreBootstrap() throws Exception {
        if (bootstrapInitialized != null) {
            bootstrapInitialized.setBoolean(null, bootstrapOriginal);
        }
    }

    private static void resetIntegration() throws Exception {
        Method method = SodiumIntegration.class.getDeclaredMethod("resetForTests");
        method.setAccessible(true);
        method.invoke(null);
    }

    private static void disableSort() throws Exception {
        Method method = SodiumIntegration.class.getDeclaredMethod("disableSort", Throwable.class);
        method.setAccessible(true);
        method.invoke(null, new RuntimeException("test"));
    }

    @BeforeEach
    void setUp() throws Exception {
        resetIntegration();
        SodiumStats.reset();
        CubicReplacement.setEnabled(false);
        CubicReplacement.endSection();
        CubicReplacement.resetStats();
        messages = new ArrayList<>();
        dispatcher = new CommandDispatcher<>();
        FerrumCommand.register(dispatcher);
    }

    @AfterEach
    void tearDown() throws Exception {
        resetIntegration();
        CubicReplacement.setEnabled(false);
        CubicReplacement.endSection();
        CubicReplacement.resetStats();
    }

    private static void setPresent(boolean present) throws Exception {
        Method method = SodiumIntegration.class.getDeclaredMethod("setPresentForTests", Boolean.class);
        method.setAccessible(true);
        method.invoke(null, present);
    }

    private static void setCompatible(boolean compatible) throws Exception {
        Method method = SodiumIntegration.class.getDeclaredMethod("setCompatibleForTests", Boolean.class);
        method.setAccessible(true);
        method.invoke(null, compatible);
    }

    private static void setVersion(String version) throws Exception {
        Method method = SodiumIntegration.class.getDeclaredMethod("setVersionForTests", String.class);
        method.setAccessible(true);
        method.invoke(null, version);
    }

    private FabricClientCommandSource source() {
        return (FabricClientCommandSource) Proxy.newProxyInstance(
                FerrumCommandTest.class.getClassLoader(),
                new Class<?>[]{FabricClientCommandSource.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("sendFeedback")) {
                        messages.add(((Text) args[0]).getString());
                        return null;
                    }
                    if (name.equals("toString")) {
                        return "FakeCommandSource";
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

    private int execute(String command) throws Exception {
        return dispatcher.execute(command, source());
    }

    @Test
    void registeredCommandTreeExposesExpectedSubcommands() {
        CommandNode<FabricClientCommandSource> ferrum = dispatcher.getRoot().getChild("ferrum");
        assertNotNull(ferrum);
        assertNotNull(ferrum.getChild("status"));
        CommandNode<FabricClientCommandSource> sodium = ferrum.getChild("sodium");
        assertNotNull(sodium);
        assertNotNull(sodium.getChild("reset"));
        CommandNode<FabricClientCommandSource> verify = sodium.getChild("verify");
        assertNotNull(verify);
        assertNotNull(verify.getChild("on"));
        assertNotNull(verify.getChild("off"));
        CommandNode<FabricClientCommandSource> cubic = ferrum.getChild("cubic");
        assertNotNull(cubic);
        assertNotNull(cubic.getChild("status"));
        assertNotNull(cubic.getChild("on"));
        assertNotNull(cubic.getChild("off"));
        assertNotNull(cubic.getChild("reset"));
    }

    @Test
    void modVersionUsesLoaderMetadataOrUnknownFallback() throws Exception {
        String version = FerrumClient.version();
        assertNotNull(version);
        assertFalse(version.isBlank());

        boolean loaderAvailable;
        try {
            net.fabricmc.loader.api.FabricLoader.getInstance();
            loaderAvailable = true;
        } catch (Throwable t) {
            loaderAvailable = false;
        }
        if (!loaderAvailable) {
            assertEquals("unknown", version);
        }
    }

    @Test
    void statusReportsVersionNativeAndSodiumStateInEnglish() throws Exception {
        assertEquals(1, execute("ferrum status"));
        String version = FerrumClient.version();
        assertTrue(messages.stream().anyMatch(m -> m.equals("[Ferrum] version " + version)),
                "status lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Rust: ferrum-native")),
                "status lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Platform: ")),
                "status lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.equals("Sodium companion: Sodium not installed.")),
                "status lines: " + messages);
    }

    @Test
    void statusShowsAutoKernelsAndVerifyModeWhenSodiumPresent() throws Exception {
        setPresent(true);
        assertEquals(1, execute("ferrum status"));
        assertTrue(messages.stream().anyMatch(m -> m.equals(
                "Sodium companion: color native (auto), sort native (auto), light native (auto)")),
                "status lines: " + messages);

        messages.clear();
        SodiumIntegration.setVerifyEnabled(true);
        assertEquals(1, execute("ferrum status"));
        assertTrue(messages.stream().anyMatch(m -> m.endsWith(", verify ON")),
                "status lines: " + messages);

        messages.clear();
        disableSort();
        assertEquals(1, execute("ferrum status"));
        assertTrue(messages.stream().anyMatch(m -> m.contains("sort broken (Java fallback)")),
                "status lines: " + messages);
    }

    @Test
    void verifyToggleChangesStateAndReportsMode() throws Exception {
        setPresent(true);
        assertEquals(1, execute("ferrum sodium verify"));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("[Ferrum] Verify mode: off")));
        assertTrue(messages.stream().anyMatch(m -> m.equals("Usage: /ferrum sodium verify on|off")));
        assertFalse(SodiumIntegration.verifyEnabled());

        messages.clear();
        assertEquals(1, execute("ferrum sodium verify on"));
        assertTrue(SodiumIntegration.verifyEnabled());
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("[Ferrum] Sodium verify mode ON")));
        assertTrue(messages.stream().anyMatch(m -> m.contains("Kernels activate automatically")));

        messages.clear();
        assertEquals(1, execute("ferrum sodium verify"));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("[Ferrum] Verify mode: ON")));

        messages.clear();
        assertEquals(1, execute("ferrum sodium verify off"));
        assertFalse(SodiumIntegration.verifyEnabled());
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("[Ferrum] Sodium verify mode OFF")));
    }

    @Test
    void sodiumStatusWithoutSodiumExplainsStandaloneMode() throws Exception {
        assertEquals(1, execute("ferrum sodium"));
        assertTrue(messages.contains("[Ferrum] Sodium companion"), "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.contains("Sodium is not installed")));
    }

    @Test
    void sodiumStatusWithSodiumReportsKernelsAndEmptyCounters() throws Exception {
        setPresent(true);
        assertEquals(1, execute("ferrum sodium"));
        assertTrue(messages.stream().anyMatch(m -> m.contains("Color kernel: native (auto)")
                && m.contains("Sort kernel: native (auto)")
                && m.contains("Light kernel: native (auto)")), "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Color: no slices processed yet")));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Sort: no large translucent sorts yet")));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Light: no aligned full-face")));
        assertFalse(messages.stream().anyMatch(m -> m.contains("Light ratio")),
                "misleading light ratio must stay removed: " + messages);
    }

    @Test
    void sodiumStatusReportsCountersAndMismatches() throws Exception {
        setPresent(true);
        assertTrue(SodiumBridge.trySort(SodiumStatsTestHelper.indexBuffer(100),
                SodiumStatsTestHelper.centroids(100), null,
                SodiumStatsTestHelper.camera()), "sort should run");
        SodiumStats.recordLightNative(1000, 3);
        SodiumStats.recordLightVerifyPair(900, 300);
        for (int i = 0; i < 8; i++) {
            SodiumStats.recordColorNative(10, 20);
        }
        SodiumStats.recordColorVerify(10, 20, 30, 40, true);

        assertEquals(1, execute("ferrum sodium"));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Sort: 1 sorts")), "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Light native: 3 faces (1 timed samples)")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith(
                "Light verify A/B (same faces): 1 pairs | Java 900.0 ns vs native 300.0 ns -> x3.00")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith(
                "  A/B scope: Java covers full calculate; native covers sample gather + JNI")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Color: 9 native slices")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.contains("mismatches: 1")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("  Native verify:")
                && m.contains("(kernel + JNI only)")), "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith(
                "  Ratio scope: native verify excludes result copyback and comparison")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("  Fallbacks: 0 | skipped")),
                "lines: " + messages);
    }

    @Test
    void resetCommandsClearStatsInEnglish() throws Exception {
        SodiumStats.recordColorNative(1, 2);
        assertEquals(1, execute("ferrum sodium reset"));
        assertTrue(messages.contains("[Ferrum] Sodium companion stats reset."));
        assertEquals(0, SodiumStats.snapshot().colorNativeCount());

    }

    @Test
    void cubicCommandTogglesReportsAndResetsInEnglish() throws Exception {
        assertEquals(1, execute("ferrum cubic"));
        assertTrue(messages.stream().anyMatch(m -> m.equals("[Ferrum] Cubic block path: OFF")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.equals("Native kernel: available")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Sections: 0 | replaced blocks: 0, skipped buried: 0")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("Faces: 0 visible, 0 culled (0.0%) | setup fallbacks: 0")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.contains("opt-in and off by default")),
                "lines: " + messages);
        assertTrue(messages.contains("Enable with /ferrum cubic on."), "lines: " + messages);

        messages.clear();
        assertEquals(1, execute("ferrum cubic on"));
        assertTrue(CubicReplacement.enabled());
        assertTrue(messages.stream().anyMatch(m -> m.startsWith("[Ferrum] Cubic block path ON")),
                "lines: " + messages);

        messages.clear();
        assertEquals(1, execute("ferrum cubic status"));
        assertTrue(messages.stream().anyMatch(m -> m.equals("[Ferrum] Cubic block path: ON")),
                "lines: " + messages);
        assertFalse(messages.stream().anyMatch(m -> m.contains("Enable with /ferrum cubic on.")),
                "enabled status must not tell the user to enable it: " + messages);

        messages.clear();
        assertEquals(1, execute("ferrum cubic off"));
        assertFalse(CubicReplacement.enabled());
        assertTrue(messages.contains("[Ferrum] Cubic block path OFF (vanilla path restored)."),
                "lines: " + messages);

        messages.clear();
        assertEquals(1, execute("ferrum cubic reset"));
        assertTrue(messages.contains("[Ferrum] Cubic replacement stats reset."), "lines: " + messages);
    }

    @Test
    void incompatibleSodiumDisablesKernelsAndExplainsTheSupportedVersion() throws Exception {
        setPresent(true);
        setVersion("0.8.16+mc1.21.11");
        setCompatible(false);
        assertFalse(SodiumIntegration.compatible());
        assertFalse(SodiumIntegration.colorReady());
        assertFalse(SodiumIntegration.sortReady());
        assertFalse(SodiumIntegration.lightReady());

        assertEquals(1, execute("ferrum status"));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith(
                "Sodium companion: incompatible Sodium 0.8.16+mc1.21.11 (requires 0.8.15 for Minecraft 1.21.11)")),
                "lines: " + messages);

        messages.clear();
        assertEquals(1, execute("ferrum sodium"));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith(
                "Sodium detected (0.8.16+mc1.21.11), but this Ferrum build supports 0.8.15 for Minecraft 1.21.11.")),
                "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.contains("Companion mixins are disabled")),
                "lines: " + messages);
        assertFalse(messages.stream().anyMatch(m -> m.startsWith("Color kernel:")),
                "incompatible Sodium must not report active kernels: " + messages);
    }

    @Test
    void cubicStatusReportsSetupCostAndSodiumBypassWarning() throws Exception {
        setPresent(true);
        assertEquals(1, execute("ferrum cubic on"));
        assertTrue(messages.stream().anyMatch(m -> m.contains("will stay idle while Sodium is installed")),
                "lines: " + messages);

        messages.clear();
        assertEquals(1, execute("ferrum cubic"));
        assertTrue(messages.stream().anyMatch(m -> m.startsWith(
                "Section setup avg: 0.0000 ms wall, 0.0000 ms CPU")), "lines: " + messages);
        assertTrue(messages.stream().anyMatch(m -> m.startsWith(
                "Sodium is installed: Sodium bypasses vanilla SectionBuilder")), "lines: " + messages);
    }
}

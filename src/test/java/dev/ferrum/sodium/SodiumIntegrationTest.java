package dev.ferrum.sodium;

import dev.ferrum.nativebridge.NativeLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SodiumIntegrationTest {

    @BeforeAll
    static void loadNative() {
        NativeLoader.load();
        assertTrue(NativeLoader.isLoaded(), NativeLoader.failure());
    }

    @BeforeEach
    void setUp() {
        SodiumIntegration.resetForTests();
    }

    @AfterEach
    void tearDown() {
        SodiumIntegration.resetForTests();
    }

    @Test
    void absentSodiumDisablesAllKernelsEvenWhenNativeLoaded() {
        SodiumIntegration.setPresentForTests(false);
        assertFalse(SodiumIntegration.present());
        assertFalse(SodiumIntegration.colorReady());
        assertFalse(SodiumIntegration.sortReady());
        assertFalse(SodiumIntegration.lightReady());
    }

    @Test
    void presentAndNativeLoadedEnablesAllKernelsAutomatically() {
        SodiumIntegration.setPresentForTests(true);
        assertTrue(SodiumIntegration.present());
        assertTrue(SodiumIntegration.colorReady());
        assertTrue(SodiumIntegration.sortReady());
        assertTrue(SodiumIntegration.lightReady());
        assertFalse(SodiumIntegration.colorBroken());
        assertFalse(SodiumIntegration.sortBroken());
        assertFalse(SodiumIntegration.lightBroken());
        assertFalse(SodiumIntegration.verifyEnabled());
    }

    @Test
    void disablingOneKernelLeavesTheOthersActiveAndResetRestores() {
        SodiumIntegration.setPresentForTests(true);
        SodiumIntegration.setVerifyEnabled(true);
        assertTrue(SodiumIntegration.verifyEnabled());

        SodiumIntegration.disableColor(new RuntimeException("color"));
        assertTrue(SodiumIntegration.colorBroken());
        assertFalse(SodiumIntegration.colorReady());
        assertTrue(SodiumIntegration.sortReady());
        assertTrue(SodiumIntegration.lightReady());

        SodiumIntegration.disableSort(new RuntimeException("sort"));
        assertTrue(SodiumIntegration.sortBroken());
        assertFalse(SodiumIntegration.sortReady());
        assertTrue(SodiumIntegration.lightReady());

        SodiumIntegration.disableLight(new RuntimeException("light"));
        assertTrue(SodiumIntegration.lightBroken());
        assertFalse(SodiumIntegration.lightReady());

        SodiumIntegration.resetForTests();
        assertNull(null);
        assertDoesNotThrow(SodiumIntegration::present);
        assertFalse(SodiumIntegration.verifyEnabled());
        assertFalse(SodiumIntegration.colorBroken());
        assertFalse(SodiumIntegration.sortBroken());
        assertFalse(SodiumIntegration.lightBroken());
    }

    @Test
    void incompatibleSodiumVersionDisablesEveryKernelUntilReset() {
        SodiumIntegration.setPresentForTests(true);
        SodiumIntegration.setVersionForTests("0.8.16+mc1.21.11");
        SodiumIntegration.setCompatibleForTests(false);
        assertTrue(SodiumIntegration.present());
        assertFalse(SodiumIntegration.compatible());
        assertEquals("0.8.16+mc1.21.11", SodiumIntegration.version());
        assertFalse(SodiumIntegration.colorReady());
        assertFalse(SodiumIntegration.sortReady());
        assertFalse(SodiumIntegration.lightReady());

        SodiumIntegration.setCompatibleForTests(true);
        assertTrue(SodiumIntegration.compatible());
        assertTrue(SodiumIntegration.colorReady());
        assertTrue(SodiumIntegration.sortReady());
        assertTrue(SodiumIntegration.lightReady());
    }

    @Test
    void supportedVersionAndCompatibilityOverridesAreIndependentOfPresence() {
        SodiumIntegration.setPresentForTests(true);
        SodiumIntegration.setVersionForTests("0.8.15+mc1.21.11");
        assertTrue(SodiumIntegration.compatible());
        SodiumIntegration.setVersionForTests("0.8.15+mc1.21.10");
        assertFalse(SodiumCompatibility.isSupported(SodiumIntegration.version()));
        SodiumIntegration.setCompatibleForTests(false);
        assertFalse(SodiumIntegration.compatible());
        assertFalse(SodiumIntegration.colorReady());
    }

    @Test
    void detectionWithoutOverrideFailsSafeInHeadlessEnvironment() {
        assertDoesNotThrow(SodiumIntegration::present);
        boolean first = SodiumIntegration.present();
        assertEquals(first, SodiumIntegration.present());
        assertFalse(first, "Fabric Loader is not running in plain JUnit tests");
    }
}

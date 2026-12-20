package dev.ferrum.sodium;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SodiumStatsTest {

    @BeforeEach
    void reset() {
        SodiumStats.reset();
    }

    @Test
    void resetClearsEverything() {
        SodiumStats.recordColorNative(100, 50);
        SodiumStats.recordColorVerify(120, 60, 300, 200, true);
        SodiumStats.recordColorFallback();
        SodiumStats.recordColorSkipped();
        SodiumStats.recordSortNative(400, 100, 90);
        SodiumStats.recordSortVerify(500, 200, 800, 300, 81, true);
        SodiumStats.recordSortFallback();
        SodiumStats.recordLightNative(1200, 400);
        SodiumStats.recordLightJava(1500, 300);
        SodiumStats.recordLightVerify(true);
        SodiumStats.recordLightFallback();
        SodiumStats.recordLightVerifyPair(900, 300);
        SodiumStats.recordLightVerifyPair(1100, 700);

        SodiumStats.Snapshot snap = SodiumStats.snapshot();
        assertEquals(2, snap.colorNativeCount());
        assertEquals(1, snap.colorVerifyCount());
        assertEquals(1, snap.colorMismatches());
        assertEquals(1, snap.colorFallbacks());
        assertEquals(1, snap.colorSkipped());
        assertEquals(2, snap.sortNativeCount());
        assertEquals(171, snap.sortQuads());
        assertEquals(1, snap.sortVerifyCount());
        assertEquals(1, snap.sortMismatches());
        assertEquals(1, snap.sortFallbacks());
        assertEquals(400, snap.lightNativeCount());
        assertEquals(1, snap.lightNativeSamples());
        assertEquals(300, snap.lightJavaCount());
        assertEquals(1, snap.lightJavaSamples());
        assertEquals(1, snap.lightVerifyCount());
        assertEquals(1, snap.lightMismatches());
        assertEquals(1, snap.lightFallbacks());
        assertEquals(2, snap.lightVerifyPairCount());
        assertEquals(1000.0, snap.lightVerifyPairJavaNs(), 1e-9);
        assertEquals(500.0, snap.lightVerifyPairNativeNs(), 1e-9);
        assertEquals(2.0, snap.lightVerifyPairRatio(), 1e-9);

        SodiumStats.reset();
        snap = SodiumStats.snapshot();
        assertEquals(0, snap.colorNativeCount());
        assertEquals(0, snap.colorNativeWall());
        assertEquals(0, snap.colorNativeCpu());
        assertEquals(0, snap.colorVerifyCount());
        assertEquals(0, snap.colorMismatches());
        assertEquals(0, snap.colorFallbacks());
        assertEquals(0, snap.colorSkipped());
        assertEquals(0, snap.sortNativeCount());
        assertEquals(0, snap.sortQuads());
        assertEquals(0, snap.sortVerifyCount());
        assertEquals(0, snap.sortMismatches());
        assertEquals(0, snap.sortFallbacks());
        assertEquals(0, snap.lightNativeCount());
        assertEquals(0, snap.lightNativeSamples());
        assertEquals(0, snap.lightJavaCount());
        assertEquals(0, snap.lightJavaSamples());
        assertEquals(0, snap.lightVerifyCount());
        assertEquals(0, snap.lightMismatches());
        assertEquals(0, snap.lightFallbacks());
        assertEquals(0, snap.lightVerifyPairCount());
        assertEquals(0.0, snap.lightVerifyPairJavaNs());
        assertEquals(0.0, snap.lightVerifyPairNativeNs());
        assertEquals(0.0, snap.lightVerifyPairRatio());
    }

    @Test
    void averagesAndRatiosUseCpuWhenPresentOtherwiseWall() {
        SodiumStats.Snapshot empty = SodiumStats.snapshot();
        assertEquals(0.0, empty.colorNativeWallMs());
        assertEquals(0.0, empty.colorNativeCpuMs());
        assertEquals(0.0, empty.colorJavaWallMs());
        assertEquals(0.0, empty.colorJavaCpuMs());
        assertEquals(0.0, empty.colorRatio());
        assertEquals(0.0, empty.sortNativeWallMs());
        assertEquals(0.0, empty.sortJavaWallMs());
        assertEquals(0.0, empty.sortRatio());
        assertEquals(0.0, empty.sortQuadsPerCall());
        assertEquals(0.0, empty.lightNativeWallNs());
        assertEquals(0.0, empty.lightJavaWallNs());

        SodiumStats.recordColorVerify(2_000_000L, 1_000_000L, 6_000_000L, 4_000_000L, false);
        SodiumStats.recordColorNative(4_000_000L, 2_000_000L);
        SodiumStats.Snapshot cpu = SodiumStats.snapshot();
        assertEquals(2, cpu.colorNativeCount());
        assertEquals(1, cpu.colorVerifyCount());
        assertEquals(3.0, cpu.colorNativeWallMs(), 1e-9);
        assertEquals(1.5, cpu.colorNativeCpuMs(), 1e-9);
        assertEquals(6.0, cpu.colorJavaWallMs(), 1e-9);
        assertEquals(4.0, cpu.colorJavaCpuMs(), 1e-9);
        assertEquals(2.0, cpu.colorVerifyNativeWallMs(), 1e-9);
        assertEquals(1.0, cpu.colorVerifyNativeCpuMs(), 1e-9);
        assertTrue(cpu.colorRatioUsesCpu());
        assertEquals(4.0, cpu.colorRatio(), 1e-9);

        SodiumStats.recordSortVerify(1_000_000L, -1L, 5_000_000L, -1L, 81, false);
        SodiumStats.recordSortNative(3_000_000L, -1L, 19);
        SodiumStats.Snapshot wall = SodiumStats.snapshot();
        assertEquals(2, wall.sortNativeCount());
        assertEquals(100, wall.sortQuads());
        assertEquals(50.0, wall.sortQuadsPerCall(), 1e-9);
        assertEquals(2.0, wall.sortNativeWallMs(), 1e-9);
        assertEquals(0.0, wall.sortNativeCpuMs(), 1e-9);
        assertEquals(5.0, wall.sortJavaWallMs(), 1e-9);
        assertEquals(0.0, wall.sortJavaCpuMs(), 1e-9);
        assertEquals(1.0, wall.sortVerifyNativeWallMs(), 1e-9);
        assertEquals(0.0, wall.sortVerifyNativeCpuMs(), 1e-9);
        assertFalse(wall.sortRatioUsesCpu());
        assertEquals(5.0, wall.sortRatio(), 1e-9);

        SodiumStats.recordLightNative(1_000L, 64);
        SodiumStats.recordLightNative(3_000L, 64);
        SodiumStats.recordLightJava(600L, 10);
        SodiumStats.Snapshot light = SodiumStats.snapshot();
        assertEquals(128, light.lightNativeCount());
        assertEquals(2, light.lightNativeSamples());
        assertEquals(10, light.lightJavaCount());
        assertEquals(1, light.lightJavaSamples());
        assertEquals(2_000.0, light.lightNativeWallNs(), 1e-9);
        assertEquals(600.0, light.lightJavaWallNs(), 1e-9);
    }

    @Test
    void cpuRatioFallsBackToWallWhenNativeCpuMissing() {
        SodiumStats.recordColorVerify(1_000_000L, -1L, 5_000_000L, 4_000_000L, false);
        SodiumStats.Snapshot snap = SodiumStats.snapshot();
        assertEquals(0.0, snap.colorNativeCpuMs(), 1e-9);
        assertEquals(4.0, snap.colorJavaCpuMs(), 1e-9);
        assertFalse(snap.colorRatioUsesCpu());
        assertEquals(5.0, snap.colorRatio(), 1e-9);
    }
}

package dev.ferrum.sodium;

import dev.ferrum.FerrumClient;

import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;

public final class SodiumStats {
    private static final LongAdder COLOR_NATIVE_COUNT = new LongAdder();
    private static final LongAdder COLOR_NATIVE_WALL = new LongAdder();
    private static final LongAdder COLOR_NATIVE_CPU = new LongAdder();
    private static final LongAdder COLOR_VERIFY_COUNT = new LongAdder();
    private static final LongAdder COLOR_VERIFY_NATIVE_WALL = new LongAdder();
    private static final LongAdder COLOR_VERIFY_NATIVE_CPU = new LongAdder();
    private static final LongAdder COLOR_JAVA_WALL = new LongAdder();
    private static final LongAdder COLOR_JAVA_CPU = new LongAdder();
    private static final LongAdder COLOR_MISMATCHES = new LongAdder();
    private static final LongAdder COLOR_FALLBACKS = new LongAdder();
    private static final LongAdder COLOR_SKIPPED = new LongAdder();

    private static final LongAdder SORT_NATIVE_COUNT = new LongAdder();
    private static final LongAdder SORT_QUADS = new LongAdder();
    private static final LongAdder SORT_NATIVE_WALL = new LongAdder();
    private static final LongAdder SORT_NATIVE_CPU = new LongAdder();
    private static final LongAdder SORT_VERIFY_COUNT = new LongAdder();
    private static final LongAdder SORT_VERIFY_NATIVE_WALL = new LongAdder();
    private static final LongAdder SORT_VERIFY_NATIVE_CPU = new LongAdder();
    private static final LongAdder SORT_JAVA_WALL = new LongAdder();
    private static final LongAdder SORT_JAVA_CPU = new LongAdder();
    private static final LongAdder SORT_MISMATCHES = new LongAdder();
    private static final LongAdder SORT_FALLBACKS = new LongAdder();

    private static final LongAdder LIGHT_NATIVE_COUNT = new LongAdder();
    private static final LongAdder LIGHT_NATIVE_SAMPLES = new LongAdder();
    private static final LongAdder LIGHT_NATIVE_WALL = new LongAdder();
    private static final LongAdder LIGHT_VERIFY_COUNT = new LongAdder();
    private static final LongAdder LIGHT_JAVA_COUNT = new LongAdder();
    private static final LongAdder LIGHT_JAVA_SAMPLES = new LongAdder();
    private static final LongAdder LIGHT_JAVA_WALL = new LongAdder();
    private static final LongAdder LIGHT_MISMATCHES = new LongAdder();
    private static final LongAdder LIGHT_FALLBACKS = new LongAdder();
    private static final LongAdder LIGHT_VERIFY_PAIR_COUNT = new LongAdder();
    private static final LongAdder LIGHT_VERIFY_PAIR_JAVA_WALL = new LongAdder();
    private static final LongAdder LIGHT_VERIFY_PAIR_NATIVE_WALL = new LongAdder();
    private static volatile long lightLastLoggedCount;

    private SodiumStats() {
    }

    public static void recordColorNative(long wall, long cpu) {
        COLOR_NATIVE_COUNT.increment();
        COLOR_NATIVE_WALL.add(wall);
        if (cpu >= 0) {
            COLOR_NATIVE_CPU.add(cpu);
        }
        long count = COLOR_NATIVE_COUNT.sum();
        if (count % 1024 == 0) {
            long cpuTotal = COLOR_NATIVE_CPU.sum();
            String cpuText = cpuTotal > 0
                    ? String.format(Locale.ROOT, ", %.3f ms CPU", cpuTotal / 1e6 / count)
                    : "";
            FerrumClient.LOGGER.info(String.format(Locale.ROOT,
                    "[Ferrum] sodium color: %d slices, native avg %.3f ms wall%s",
                    count, COLOR_NATIVE_WALL.sum() / 1e6 / count, cpuText));
        }
    }

    public static boolean recordColorVerify(long nativeWall, long nativeCpu, long javaWall, long javaCpu,
                                            boolean mismatch) {
        COLOR_NATIVE_COUNT.increment();
        COLOR_NATIVE_WALL.add(nativeWall);
        if (nativeCpu >= 0) {
            COLOR_NATIVE_CPU.add(nativeCpu);
        }
        COLOR_VERIFY_COUNT.increment();
        COLOR_VERIFY_NATIVE_WALL.add(nativeWall);
        if (nativeCpu >= 0) {
            COLOR_VERIFY_NATIVE_CPU.add(nativeCpu);
        }
        COLOR_JAVA_WALL.add(javaWall);
        if (javaCpu >= 0) {
            COLOR_JAVA_CPU.add(javaCpu);
        }
        if (mismatch) {
            COLOR_MISMATCHES.increment();
        }
        return mismatch;
    }

    public static void recordColorFallback() {
        COLOR_FALLBACKS.increment();
    }

    public static void recordColorSkipped() {
        COLOR_SKIPPED.increment();
    }

    public static void recordSortNative(long wall, long cpu, int quads) {
        SORT_NATIVE_COUNT.increment();
        SORT_QUADS.add(quads);
        SORT_NATIVE_WALL.add(wall);
        if (cpu >= 0) {
            SORT_NATIVE_CPU.add(cpu);
        }
    }

    public static void recordSortVerify(long nativeWall, long nativeCpu, long javaWall, long javaCpu,
                                        int quads, boolean mismatch) {
        SORT_NATIVE_COUNT.increment();
        SORT_QUADS.add(quads);
        SORT_NATIVE_WALL.add(nativeWall);
        if (nativeCpu >= 0) {
            SORT_NATIVE_CPU.add(nativeCpu);
        }
        SORT_VERIFY_COUNT.increment();
        SORT_VERIFY_NATIVE_WALL.add(nativeWall);
        if (nativeCpu >= 0) {
            SORT_VERIFY_NATIVE_CPU.add(nativeCpu);
        }
        SORT_JAVA_WALL.add(javaWall);
        if (javaCpu >= 0) {
            SORT_JAVA_CPU.add(javaCpu);
        }
        if (mismatch) {
            SORT_MISMATCHES.increment();
        }
    }

    public static void recordSortFallback() {
        SORT_FALLBACKS.increment();
    }

    public static void recordLightNative(long sampledWall, int faces) {
        LIGHT_NATIVE_COUNT.add(faces);
        LIGHT_NATIVE_SAMPLES.increment();
        LIGHT_NATIVE_WALL.add(sampledWall);
        long count = LIGHT_NATIVE_COUNT.sum();
        long last = lightLastLoggedCount;
        if (count - last >= 65536) {
            lightLastLoggedCount = count;
            long samples = LIGHT_NATIVE_SAMPLES.sum();
            FerrumClient.LOGGER.info(String.format(Locale.ROOT,
                    "[Ferrum] sodium light: %d faces, sampled avg %.1f ns wall",
                    count, (double) LIGHT_NATIVE_WALL.sum() / samples));
        }
    }

    public static void recordLightJava(long sampledWall, int faces) {
        LIGHT_JAVA_COUNT.add(faces);
        LIGHT_JAVA_SAMPLES.increment();
        LIGHT_JAVA_WALL.add(sampledWall);
    }

    public static void recordLightVerify(boolean mismatch) {
        LIGHT_VERIFY_COUNT.increment();
        if (mismatch) {
            LIGHT_MISMATCHES.increment();
        }
    }

    public static void recordLightFallback() {
        LIGHT_FALLBACKS.increment();
    }

    public static void recordLightVerifyPair(long javaWall, long nativeWall) {
        LIGHT_VERIFY_PAIR_COUNT.increment();
        LIGHT_VERIFY_PAIR_JAVA_WALL.add(javaWall);
        LIGHT_VERIFY_PAIR_NATIVE_WALL.add(nativeWall);
    }

    public static Snapshot snapshot() {
        return new Snapshot(
                COLOR_NATIVE_COUNT.sum(), COLOR_NATIVE_WALL.sum(), COLOR_NATIVE_CPU.sum(),
                COLOR_VERIFY_COUNT.sum(), COLOR_VERIFY_NATIVE_WALL.sum(), COLOR_VERIFY_NATIVE_CPU.sum(),
                COLOR_JAVA_WALL.sum(), COLOR_JAVA_CPU.sum(),
                COLOR_MISMATCHES.sum(), COLOR_FALLBACKS.sum(), COLOR_SKIPPED.sum(),
                SORT_NATIVE_COUNT.sum(), SORT_QUADS.sum(), SORT_NATIVE_WALL.sum(), SORT_NATIVE_CPU.sum(),
                SORT_VERIFY_COUNT.sum(), SORT_VERIFY_NATIVE_WALL.sum(), SORT_VERIFY_NATIVE_CPU.sum(),
                SORT_JAVA_WALL.sum(), SORT_JAVA_CPU.sum(),
                SORT_MISMATCHES.sum(), SORT_FALLBACKS.sum(),
                LIGHT_NATIVE_COUNT.sum(), LIGHT_NATIVE_SAMPLES.sum(), LIGHT_NATIVE_WALL.sum(),
                LIGHT_VERIFY_COUNT.sum(),
                LIGHT_JAVA_COUNT.sum(), LIGHT_JAVA_SAMPLES.sum(), LIGHT_JAVA_WALL.sum(),
                LIGHT_MISMATCHES.sum(), LIGHT_FALLBACKS.sum(),
                LIGHT_VERIFY_PAIR_COUNT.sum(), LIGHT_VERIFY_PAIR_JAVA_WALL.sum(),
                LIGHT_VERIFY_PAIR_NATIVE_WALL.sum());
    }

    public static void reset() {
        COLOR_NATIVE_COUNT.reset();
        COLOR_NATIVE_WALL.reset();
        COLOR_NATIVE_CPU.reset();
        COLOR_VERIFY_COUNT.reset();
        COLOR_VERIFY_NATIVE_WALL.reset();
        COLOR_VERIFY_NATIVE_CPU.reset();
        COLOR_JAVA_WALL.reset();
        COLOR_JAVA_CPU.reset();
        COLOR_MISMATCHES.reset();
        COLOR_FALLBACKS.reset();
        COLOR_SKIPPED.reset();

        SORT_NATIVE_COUNT.reset();
        SORT_QUADS.reset();
        SORT_NATIVE_WALL.reset();
        SORT_NATIVE_CPU.reset();
        SORT_VERIFY_COUNT.reset();
        SORT_VERIFY_NATIVE_WALL.reset();
        SORT_VERIFY_NATIVE_CPU.reset();
        SORT_JAVA_WALL.reset();
        SORT_JAVA_CPU.reset();
        SORT_MISMATCHES.reset();
        SORT_FALLBACKS.reset();

        LIGHT_NATIVE_COUNT.reset();
        LIGHT_NATIVE_SAMPLES.reset();
        LIGHT_NATIVE_WALL.reset();
        LIGHT_VERIFY_COUNT.reset();
        LIGHT_JAVA_COUNT.reset();
        LIGHT_JAVA_SAMPLES.reset();
        LIGHT_JAVA_WALL.reset();
        LIGHT_MISMATCHES.reset();
        LIGHT_FALLBACKS.reset();
        LIGHT_VERIFY_PAIR_COUNT.reset();
        LIGHT_VERIFY_PAIR_JAVA_WALL.reset();
        LIGHT_VERIFY_PAIR_NATIVE_WALL.reset();
        lightLastLoggedCount = 0L;
    }

    public record Snapshot(
            long colorNativeCount, long colorNativeWall, long colorNativeCpu,
            long colorVerifyCount, long colorVerifyNativeWall, long colorVerifyNativeCpu,
            long colorJavaWall, long colorJavaCpu,
            long colorMismatches, long colorFallbacks, long colorSkipped,
            long sortNativeCount, long sortQuads, long sortNativeWall, long sortNativeCpu,
            long sortVerifyCount, long sortVerifyNativeWall, long sortVerifyNativeCpu,
            long sortJavaWall, long sortJavaCpu,
            long sortMismatches, long sortFallbacks,
            long lightNativeCount, long lightNativeSamples, long lightNativeWall,
            long lightVerifyCount,
            long lightJavaCount, long lightJavaSamples, long lightJavaWall,
            long lightMismatches, long lightFallbacks,
            long lightVerifyPairCount, long lightVerifyPairJavaWall,
            long lightVerifyPairNativeWall) {

        private static double avg(long nanos, long count) {
            return count == 0 ? 0.0 : nanos / 1e6 / count;
        }

        private static double countWithPositive(long nanos, long count) {
            return count == 0 ? 0.0 : nanos / 1e6 / count;
        }

        public double colorNativeWallMs() {
            return avg(colorNativeWall, colorNativeCount);
        }

        public double colorNativeCpuMs() {
            return avg(colorNativeCpu, colorNativeCount);
        }

        public double colorVerifyNativeWallMs() {
            return avg(colorVerifyNativeWall, colorVerifyCount);
        }

        public double colorVerifyNativeCpuMs() {
            return countWithPositive(colorVerifyNativeCpu, colorVerifyCount);
        }

        public double colorJavaWallMs() {
            return avg(colorJavaWall, colorVerifyCount);
        }

        public double colorJavaCpuMs() {
            return avg(colorJavaCpu, colorVerifyCount);
        }

        public double sortNativeWallMs() {
            return avg(sortNativeWall, sortNativeCount);
        }

        public double sortNativeCpuMs() {
            return avg(sortNativeCpu, sortNativeCount);
        }

        public double sortVerifyNativeWallMs() {
            return avg(sortVerifyNativeWall, sortVerifyCount);
        }

        public double sortVerifyNativeCpuMs() {
            return countWithPositive(sortVerifyNativeCpu, sortVerifyCount);
        }

        public double sortJavaWallMs() {
            return avg(sortJavaWall, sortVerifyCount);
        }

        public double sortJavaCpuMs() {
            return avg(sortJavaCpu, sortVerifyCount);
        }

        public double sortQuadsPerCall() {
            return sortNativeCount == 0 ? 0.0 : (double) sortQuads / sortNativeCount;
        }

        public double lightNativeWallNs() {
            return lightNativeSamples == 0 ? 0.0 : (double) lightNativeWall / lightNativeSamples;
        }

        public double lightJavaWallNs() {
            return lightJavaSamples == 0 ? 0.0 : (double) lightJavaWall / lightJavaSamples;
        }

        public double lightVerifyPairJavaNs() {
            return lightVerifyPairCount == 0 ? 0.0 : (double) lightVerifyPairJavaWall / lightVerifyPairCount;
        }

        public double lightVerifyPairNativeNs() {
            return lightVerifyPairCount == 0 ? 0.0 : (double) lightVerifyPairNativeWall / lightVerifyPairCount;
        }

        public double lightVerifyPairRatio() {
            return lightVerifyPairNativeWall == 0 ? 0.0
                    : (double) lightVerifyPairJavaWall / (double) lightVerifyPairNativeWall;
        }

        public boolean colorRatioUsesCpu() {
            return colorJavaCpu > 0 && colorVerifyNativeCpu > 0;
        }

        public double colorRatio() {
            if (colorVerifyCount == 0) {
                return 0.0;
            }
            long java = colorRatioUsesCpu() ? colorJavaCpu : colorJavaWall;
            long nativeTime = colorRatioUsesCpu() ? colorVerifyNativeCpu : colorVerifyNativeWall;
            return nativeTime == 0 ? 0.0 : (double) java / nativeTime;
        }

        public boolean sortRatioUsesCpu() {
            return sortJavaCpu > 0 && sortVerifyNativeCpu > 0;
        }

        public double sortRatio() {
            if (sortVerifyCount == 0) {
                return 0.0;
            }
            long java = sortRatioUsesCpu() ? sortJavaCpu : sortJavaWall;
            long nativeTime = sortRatioUsesCpu() ? sortVerifyNativeCpu : sortVerifyNativeWall;
            return nativeTime == 0 ? 0.0 : (double) java / nativeTime;
        }

    }
}

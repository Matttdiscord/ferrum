package dev.ferrum.util;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

public final class CpuTime {
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final boolean SUPPORTED = detect();

    private CpuTime() {
    }

    private static boolean detect() {
        try {
            if (!THREADS.isThreadCpuTimeSupported()) {
                return false;
            }
            if (!THREADS.isThreadCpuTimeEnabled()) {
                THREADS.setThreadCpuTimeEnabled(true);
            }
            return THREADS.isThreadCpuTimeEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    public static long now() {
        return SUPPORTED ? THREADS.getCurrentThreadCpuTime() : -1L;
    }
}

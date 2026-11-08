package com.oninxl.prismsonal.hook;

import java.util.Locale;

/** Monotonic traffic counters and presentation, independent of SystemUI's refresh loop. */
final class NetworkSpeedSample {
    private static final long MAX_SAMPLE_GAP_MS = 30000L;
    private long time = -1L;
    private long tx;
    private long rx;
    private long upload;
    private long download;
    private boolean available;

    void reset() {
        time = -1L;
        upload = download = 0L;
        available = false;
    }

    void update(long now, long newTx, long newRx) {
        if (newTx < 0 || newRx < 0) {
            reset();
            return;
        }
        if (time < 0 || now <= time || now - time > MAX_SAMPLE_GAP_MS
                || newTx < tx || newRx < rx) {
            upload = download = 0L;
        } else {
            long elapsed = now - time;
            upload = rate(newTx - tx, elapsed);
            download = rate(newRx - rx, elapsed);
        }
        time = now;
        tx = newTx;
        rx = newRx;
        available = true;
    }

    private static long rate(long bytes, long elapsedMs) {
        return (long) Math.min(Long.MAX_VALUE, (double) bytes * 1000d / elapsedMs);
    }

    String text(String mode, boolean hideSlow, int thresholdKb) {
        if (!available) return "";
        long threshold = Math.max(1, Math.min(2048, thresholdKb)) * 1024L;
        boolean downOnly = !"dual".equals(mode) && !"single".equals(mode);
        if (hideSlow && download < threshold && (downOnly || upload < threshold)) return "";
        String down = format(download);
        if (downOnly) return down;
        String up = format(upload) + "↑";
        return up + ("dual".equals(mode) ? "\n" : " ") + down + "↓";
    }

    private static String format(long bytesPerSecond) {
        double value = bytesPerSecond;
        String unit = "B/s";
        if (value >= 1073741824d) {
            value /= 1073741824d;
            unit = "G/s";
        } else if (value >= 1048576d) {
            value /= 1048576d;
            unit = "M/s";
        } else if (value >= 1024d) {
            value /= 1024d;
            unit = "K/s";
        }
        int decimals = value < 10d ? 2 : value < 100d ? 1 : 0;
        return String.format(Locale.ROOT, "%." + decimals + "f", value) + unit;
    }
}

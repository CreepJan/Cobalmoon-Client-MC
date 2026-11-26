/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.perf;

import java.util.Arrays;

/**
 * A measurement of real frames, to compare profiles in the same scene: average FPS, the "1 % low" (the frame rate of
 * the slowest 1 % of frames, which shows stutters an average hides) and the slowest frame. Nothing is estimated: only
 * frames that were actually drawn count.
 */
public final class FrameStats {
    /** One finished measurement. */
    public record Result(String label, int frames, double seconds, double avgFps, double onePercentLowFps, double worstMs) {}

    private long[] times = new long[4096]; // frame times in nanoseconds
    private int count;
    private long last, started, durationNanos;
    private String label = "";
    private boolean running;

    /** Starts measuring for {@code seconds}; {@code label} names it (the profile, say). */
    public void start(String label, double seconds, long now) {
        this.label = label;
        durationNanos = (long) (seconds * 1e9);
        count = 0;
        last = 0;
        started = now;
        running = true;
    }

    public boolean running() { return running; }

    /** 0..1 of the measurement done. */
    public float progress(long now) {
        return running ? Math.min(1f, (now - started) / (float) durationNanos) : 0f;
    }

    public void cancel() { running = false; }

    /** Call once per drawn frame. Returns the result when the measurement just ended, otherwise null. */
    public Result frame(long now) {
        if (!running) return null;
        if (last != 0) {
            if (count == times.length) times = Arrays.copyOf(times, times.length * 2);
            times[count++] = now - last;
        }
        last = now;
        if (now - started < durationNanos) return null;
        running = false;
        return result(label, Arrays.copyOf(times, count));
    }

    /** The numbers for a list of frame times (nanoseconds). Tested. */
    static Result result(String label, long[] frameNanos) {
        int n = frameNanos.length;
        if (n == 0) return new Result(label, 0, 0, 0, 0, 0);
        long total = 0;
        for (long t : frameNanos) total += t;
        long[] sorted = frameNanos.clone();
        Arrays.sort(sorted);
        int slowest = Math.max(1, (int) Math.ceil(n * 0.01)); // the slowest 1 % of frames
        long slowTotal = 0;
        for (int i = n - slowest; i < n; i++) slowTotal += sorted[i];
        double seconds = total / 1e9;
        return new Result(label, n, seconds, n / seconds, slowest / (slowTotal / 1e9), sorted[n - 1] / 1e6);
    }
}

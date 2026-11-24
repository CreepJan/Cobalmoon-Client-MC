/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.combat;

/**
 * Times between your attacks and the server confirming the damage (the hurt event it sends back): the last delay, an
 * average and spread over the last hits, how many attacks registered, how many fell in the target's hurt immunity
 * (they could not register) and how many clicks hit something. Only measures; nothing is changed or sent. Pure Java,
 * unit-tested; a fixed ring of samples.
 */
public final class HitStats {
    /** An attack waits this long for its confirmation before it counts as not registered. */
    public static final long WINDOW_NANOS = 1_000_000_000L;
    public static final int MAX_SAMPLES = 64;

    private static final int PENDING = 16;
    private final int[] pendingId = new int[PENDING];
    private final long[] pendingAt = new long[PENDING];
    private final boolean[] pendingImmune = new boolean[PENDING];
    private final float[] pendingCharge = new float[PENDING];
    private int pendingCount;

    private final float[] delays = new float[MAX_SAMPLES]; // ms, newest last
    private int sampleCount, sampleStart;
    private int attacks, registered, missed, immune, clicks;
    private float lastDelay = Float.NaN, lastCharge = Float.NaN;
    private long lastHitAt;

    /** A left click in game (hit or not). */
    public void click() { clicks++; }

    /**
     * You attacked entity {@code id} at {@code nanos}; {@code immune}: it was still in its hurt immunity (the hit
     * cannot register); {@code charge}: how charged the attack was (1 = full).
     */
    public void attack(int id, long nanos, boolean immune, float charge) {
        attacks++;
        // a new attack on the same target replaces the one still waiting
        for (int i = 0; i < pendingCount; i++) {
            if (pendingId[i] == id) {
                resolveMiss(i);
                remove(i);
                break;
            }
        }
        if (pendingCount == PENDING) {
            resolveMiss(0);
            remove(0);
        }
        pendingId[pendingCount] = id;
        pendingAt[pendingCount] = nanos;
        pendingImmune[pendingCount] = immune;
        pendingCharge[pendingCount] = charge;
        pendingCount++;
    }

    /** The server says entity {@code id} was hurt at {@code nanos}: a registered hit if we attacked it just before. */
    public void damaged(int id, long nanos) {
        for (int i = 0; i < pendingCount; i++) {
            if (pendingId[i] != id) continue;
            long d = nanos - pendingAt[i];
            if (d < 0 || d > WINDOW_NANOS) return;
            registered++;
            lastDelay = d / 1e6f;
            lastCharge = pendingCharge[i];
            lastHitAt = nanos;
            addSample(lastDelay);
            remove(i);
            return;
        }
    }

    /** Ages the waiting attacks: those past the window become "not registered" (or "in immunity"). */
    public void tick(long nanos) {
        for (int i = pendingCount - 1; i >= 0; i--) {
            if (nanos - pendingAt[i] > WINDOW_NANOS) {
                resolveMiss(i);
                remove(i);
            }
        }
    }

    private void resolveMiss(int i) {
        if (pendingImmune[i]) immune++;
        else missed++;
    }

    private void remove(int i) {
        for (int k = i; k < pendingCount - 1; k++) {
            pendingId[k] = pendingId[k + 1];
            pendingAt[k] = pendingAt[k + 1];
            pendingImmune[k] = pendingImmune[k + 1];
            pendingCharge[k] = pendingCharge[k + 1];
        }
        pendingCount--;
    }

    private void addSample(float ms) {
        if (sampleCount < MAX_SAMPLES) {
            delays[(sampleStart + sampleCount) % MAX_SAMPLES] = ms;
            sampleCount++;
        } else {
            delays[sampleStart] = ms;
            sampleStart = (sampleStart + 1) % MAX_SAMPLES;
        }
    }

    public void reset() {
        pendingCount = sampleCount = sampleStart = 0;
        attacks = registered = missed = immune = clicks = 0;
        lastDelay = lastCharge = Float.NaN;
    }

    // ---- reading ----------------------------------------------------------------------------------------------

    public float lastDelay() { return lastDelay; }

    public float lastCharge() { return lastCharge; }

    public long lastHitAt() { return lastHitAt; }

    /** The last {@code n} delays (ms), oldest first (n ≤ what is kept). */
    public int recent(float[] out, int n) {
        int k = Math.min(Math.min(n, sampleCount), out.length);
        for (int i = 0; i < k; i++) out[i] = delays[(sampleStart + sampleCount - k + i) % MAX_SAMPLES];
        return k;
    }

    /** Average of the last {@code n} delays, NaN if none. Tested. */
    public float average(int n) {
        int k = Math.min(n, sampleCount);
        if (k == 0) return Float.NaN;
        float s = 0;
        for (int i = 0; i < k; i++) s += delays[(sampleStart + sampleCount - k + i) % MAX_SAMPLES];
        return s / k;
    }

    /** How much the last {@code n} delays vary (standard deviation, ms). Tested. */
    public float spread(int n) {
        int k = Math.min(n, sampleCount);
        if (k < 2) return Float.NaN;
        float avg = average(n), s = 0;
        for (int i = 0; i < k; i++) {
            float d = delays[(sampleStart + sampleCount - k + i) % MAX_SAMPLES] - avg;
            s += d * d;
        }
        return (float) Math.sqrt(s / (k - 1));
    }

    public int attacks() { return attacks; }

    public int registered() { return registered; }

    public int missed() { return missed; }

    public int immune() { return immune; }

    public int clicks() { return clicks; }

    /** Share of attacks that registered (0..1), NaN before any decided attack. */
    public float registeredShare() {
        int decided = registered + missed + immune;
        return decided == 0 ? Float.NaN : registered / (float) decided;
    }

    /** Share of clicks that hit an entity (0..1), NaN before any click. */
    public float accuracy() {
        return clicks == 0 ? Float.NaN : Math.min(1f, attacks / (float) clicks);
    }
}

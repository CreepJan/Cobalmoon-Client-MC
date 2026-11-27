/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

/**
 * One running kill effect: what was captured, which effect, when it started, a seed (so its decorative randomness is
 * the same every frame) and, when it is being cancelled, when the cancel began (it then fades out quickly).
 */
public final class KillInstance {
    public final KillSnapshot snapshot;
    public final PlayerKillEffect effect;
    public final long startNanos;
    public final long seed;
    /** System.nanoTime() of a cancel (fading out), 0 when running normally. */
    long cancelledAt;
    /** Fired the "start" hook already. */
    boolean started;
    /** One-shot moments already fired (bit per moment), so a sound plays once however many frames cross it. */
    private int fired;

    /** True the first time it is called for {@code bit} (0..31), false afterwards. */
    public boolean once(int bit) {
        int m = 1 << bit;
        if ((fired & m) != 0) return false;
        fired |= m;
        return true;
    }

    public KillInstance(KillSnapshot snapshot, PlayerKillEffect effect, long startNanos, long seed) {
        this.snapshot = snapshot;
        this.effect = effect;
        this.startNanos = startNanos;
        this.seed = seed;
    }

    /** Seconds since it started. */
    public float time(long now) { return (now - startNanos) / 1e9f; }

    /** A deterministic random number in [0, 1) for decoration {@code i} (fragments, sparks...). Tested. */
    public float random(int i) {
        long x = seed * 6364136223846793005L + i * 1442695040888963407L;
        x ^= (x >>> 33);
        x *= 0xff51afd7ed558ccdL;
        x ^= (x >>> 33);
        return (x >>> 40) / (float) (1L << 24);
    }
}

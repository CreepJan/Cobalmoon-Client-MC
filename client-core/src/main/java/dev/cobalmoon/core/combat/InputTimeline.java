/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * Your combat inputs over the last seconds (when each movement key, sprint, jump and mouse button went down and up,
 * when you attacked and when you were hurt) and the techniques they form: a W-tap (letting go of W just after a hit
 * and pressing it again), an S-tap (a short S right after a hit), a block-hit (right click just after a hit) and a
 * jump reset (jumping as you take knockback), with their timings. It only reads inputs, to practise; nothing is
 * pressed or sent. Pure Java, unit-tested; fixed rings, no allocation per frame except for found techniques.
 */
public final class InputTimeline {
    public enum Lane { W, A, S, D, SPRINT, JUMP, LMB, RMB }

    public enum Kind { W_TAP, S_TAP, BLOCK_HIT, JUMP_RESET }

    /** A technique found: when, how long after the hit/hurt it started (ms) and how long it lasted (ms, NaN if none). */
    public record Technique(Kind kind, long at, float delayMs, float durationMs) {}

    /** Timing limits, in ms. */
    public record Limits(float window, float maxOff, float blockWindow, float jumpWindow) {
        public static final Limits DEFAULT = new Limits(350, 300, 250, 120);
    }

    private static final int RING = 128, EVENTS = 32;
    private static final long PRE = 80_000_000L; // a release this little before the hit still counts

    private final long[][] times = new long[Lane.values().length][RING];
    private final boolean[][] downs = new boolean[Lane.values().length][RING];
    private final int[] count = new int[Lane.values().length], head = new int[Lane.values().length];
    private final boolean[] state = new boolean[Lane.values().length];
    private final long[] attacks = new long[EVENTS], hurts = new long[EVENTS];
    private int attackCount, attackHead, hurtCount, hurtHead;
    private final List<Long> pendingAttacks = new ArrayList<>(), pendingHurts = new ArrayList<>();
    private final int[] totals = new int[Kind.values().length];

    // ---- input ------------------------------------------------------------------------------------------------

    /** The key's state now; a change is recorded with its time. */
    public void key(Lane lane, boolean down, long nanos) {
        int l = lane.ordinal();
        if (state[l] == down) return;
        state[l] = down;
        int i = (head[l] + count[l]) % RING;
        if (count[l] == RING) head[l] = (head[l] + 1) % RING;
        else count[l]++;
        times[l][i] = nanos;
        downs[l][i] = down;
    }

    public void attack(long nanos) {
        attacks[(attackHead + attackCount) % EVENTS] = nanos;
        if (attackCount == EVENTS) attackHead = (attackHead + 1) % EVENTS;
        else attackCount++;
        pendingAttacks.add(nanos);
    }

    public void hurt(long nanos) {
        hurts[(hurtHead + hurtCount) % EVENTS] = nanos;
        if (hurtCount == EVENTS) hurtHead = (hurtHead + 1) % EVENTS;
        else hurtCount++;
        pendingHurts.add(nanos);
    }

    public boolean isDown(Lane lane) { return state[lane.ordinal()]; }

    // ---- techniques ---------------------------------------------------------------------------------------------

    /** Decides the attacks and hurts whose time windows have closed; returns the techniques found. */
    public List<Technique> poll(long now, Limits lim) {
        List<Technique> out = new ArrayList<>();
        long win = ms(lim.window()), off = ms(lim.maxOff()), block = ms(lim.blockWindow()), jump = ms(lim.jumpWindow());
        for (int i = pendingAttacks.size() - 1; i >= 0; i--) {
            long ta = pendingAttacks.get(i);
            if (now < ta + win + off) continue;
            pendingAttacks.remove(i);
            // W-tap: W let go around the hit and pressed again soon
            long r = find(Lane.W, false, ta - PRE, ta + win);
            if (r != Long.MIN_VALUE) {
                long p = find(Lane.W, true, r, r + off);
                if (p != Long.MIN_VALUE) out.add(found(Kind.W_TAP, ta, r - ta, p - r));
            }
            // S-tap: S pressed around the hit, held only briefly
            long s = find(Lane.S, true, ta - PRE, ta + win);
            if (s != Long.MIN_VALUE) {
                long u = find(Lane.S, false, s, s + off);
                if (u != Long.MIN_VALUE) out.add(found(Kind.S_TAP, ta, s - ta, u - s));
            }
            // block-hit: right click just after the hit
            long b = find(Lane.RMB, true, ta - PRE, ta + block);
            if (b != Long.MIN_VALUE) out.add(found(Kind.BLOCK_HIT, ta, b - ta, Float.NaN));
        }
        for (int i = pendingHurts.size() - 1; i >= 0; i--) {
            long th = pendingHurts.get(i);
            if (now < th + jump) continue;
            pendingHurts.remove(i);
            long j = find(Lane.JUMP, true, th - jump, th + jump);
            if (j != Long.MIN_VALUE) out.add(found(Kind.JUMP_RESET, th, j - th, Float.NaN));
        }
        out.sort((x, y) -> Long.compare(x.at(), y.at()));
        return out;
    }

    private Technique found(Kind k, long at, long delay, float duration) {
        totals[k.ordinal()]++;
        return new Technique(k, at, delay / 1e6f, duration);
    }

    private Technique found(Kind k, long at, long delay, long duration) {
        return found(k, at, delay, duration / 1e6f);
    }

    /** The first change of {@code lane} to {@code down} within [from, to], or MIN_VALUE. */
    private long find(Lane lane, boolean down, long from, long to) {
        int l = lane.ordinal();
        for (int k = 0; k < count[l]; k++) {
            int i = (head[l] + k) % RING;
            long t = times[l][i];
            if (t > to) break;
            if (t >= from && downs[l][i] == down) return t;
        }
        return Long.MIN_VALUE;
    }

    private static long ms(float v) { return (long) (v * 1_000_000L); }

    public int total(Kind k) { return totals[k.ordinal()]; }

    public void reset() {
        for (int l = 0; l < count.length; l++) {
            count[l] = 0;
            head[l] = 0;
        }
        attackCount = hurtCount = attackHead = hurtHead = 0;
        pendingAttacks.clear();
        pendingHurts.clear();
        java.util.Arrays.fill(totals, 0);
    }

    // ---- reading for the timeline -------------------------------------------------------------------------------

    /** Calls {@code bar} for every stretch the key was down within [from, now] (end = now if still down). */
    public void bars(Lane lane, long from, long now, BarSink bar) {
        int l = lane.ordinal();
        long start = Long.MIN_VALUE;
        // was it down before the window? look at the last change before "from"
        for (int k = 0; k < count[l]; k++) {
            int i = (head[l] + k) % RING;
            long t = times[l][i];
            if (downs[l][i]) {
                start = t;
            } else if (start != Long.MIN_VALUE) {
                if (t >= from) bar.bar(Math.max(start, from), t);
                start = Long.MIN_VALUE;
            }
        }
        if (start != Long.MIN_VALUE) bar.bar(Math.max(start, from), now);
    }

    public interface BarSink {
        void bar(long start, long end);
    }

    /** Attack times (and, with {@code hurts}, hurt times) within [from, now]. */
    public void marks(boolean hurt, long from, MarkSink sink) {
        long[] a = hurt ? hurts : attacks;
        int n = hurt ? hurtCount : attackCount, h = hurt ? hurtHead : attackHead;
        for (int k = 0; k < n; k++) {
            long t = a[(h + k) % EVENTS];
            if (t >= from) sink.mark(t);
        }
    }

    public interface MarkSink {
        void mark(long t);
    }
}

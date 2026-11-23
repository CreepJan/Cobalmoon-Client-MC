/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.trail;

/**
 * Where the local player has been: a fixed ring of samples (position, time, distance walked so far, whether it was
 * on the ground, whether the trail breaks before it), allocated once. A sample is only added after moving at least
 * {@link #MIN_STEP} blocks, so standing still adds nothing; old samples expire after the trail's lifetime. Pure Java,
 * unit-tested; no allocation while playing.
 */
public final class TrailPath {
    /** Most samples ever kept, whatever the setting. */
    public static final int HARD_CAP = 2048;
    /** Smallest move that adds a sample (blocks). */
    public static final double MIN_STEP = 0.06;
    /** A jump longer than this between two samples (teleport, respawn) breaks the trail. */
    public static final double MAX_STEP = 6;

    private final double[] x = new double[HARD_CAP], y = new double[HARD_CAP], z = new double[HARD_CAP], dist = new double[HARD_CAP];
    private final long[] time = new long[HARD_CAP], id = new long[HARD_CAP];
    private final boolean[] brk = new boolean[HARD_CAP], ground = new boolean[HARD_CAP];
    private int start, size, cap = 400;
    private long nextId;
    private boolean breakNext = true;

    /** How many samples to keep at most (clamped to 16..{@link #HARD_CAP}). */
    public void setCap(int cap) {
        this.cap = Math.max(16, Math.min(HARD_CAP, cap));
        while (size > this.cap) dropOldest();
    }

    public int cap() { return cap; }

    public int size() { return size; }

    private int at(int i) { return (start + i) % HARD_CAP; }

    public double x(int i) { return x[at(i)]; }

    public double y(int i) { return y[at(i)]; }

    public double z(int i) { return z[at(i)]; }

    public long time(int i) { return time[at(i)]; }

    /** Distance walked along the trail up to this sample (stable while the sample lives). */
    public double dist(int i) { return dist[at(i)]; }

    /** A number that never changes for this sample (for stable randomness). */
    public long id(int i) { return id[at(i)]; }

    /** Whether the trail is broken between sample {@code i - 1} and {@code i}. */
    public boolean breakBefore(int i) { return brk[at(i)]; }

    public boolean onGround(int i) { return ground[at(i)]; }

    /** The next sample starts a new piece (not joined to the last one): a pause in a movement that is not shown. */
    public void breakHere() { breakNext = true; }

    /**
     * Offers the player's position this frame; returns whether a sample was added (only after moving enough).
     */
    public boolean offer(double px, double py, double pz, long nanos, boolean onGround) {
        if (size > 0 && !breakNext) {
            int last = at(size - 1);
            double dx = px - x[last], dy = py - y[last], dz = pz - z[last];
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 < MIN_STEP * MIN_STEP) return false;
            if (d2 > MAX_STEP * MAX_STEP) breakNext = true;
        }
        if (size >= cap) dropOldest();
        int i = at(size);
        double walked = 0;
        if (size > 0) {
            int last = at(size - 1);
            walked = dist[last] + (breakNext ? 0 : Math.sqrt((px - x[last]) * (px - x[last]) + (py - y[last]) * (py - y[last]) + (pz - z[last]) * (pz - z[last])));
        }
        x[i] = px;
        y[i] = py;
        z[i] = pz;
        time[i] = nanos;
        dist[i] = walked;
        id[i] = nextId++;
        brk[i] = breakNext || size == 0;
        ground[i] = onGround;
        breakNext = false;
        size++;
        return true;
    }

    /** Drops samples older than {@code lifeNanos}. */
    public void expire(long now, long lifeNanos) {
        while (size > 0 && now - time[start] > lifeNanos) dropOldest();
    }

    private void dropOldest() {
        start = (start + 1) % HARD_CAP;
        size--;
        if (size > 0) brk[start] = true; // the new oldest starts a piece
    }

    public void clear() {
        start = 0;
        size = 0;
        breakNext = true;
    }
}

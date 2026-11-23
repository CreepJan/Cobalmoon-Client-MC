/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.landing;

/**
 * Tells a real landing from walking about: fed the local player's state once per tick, it answers when the player
 * touches a surface again after a jump (rose at least {@code minRise} above where it left the ground) or, when wanted,
 * after a fall (dropped at least {@code minFall}). Walking on uneven ground, stepping up a block or a slab (the
 * player never leaves the ground) and standing still never count, and neither does anything while swimming, flying,
 * climbing, gliding or riding. It only reads positions; nothing is changed. Pure Java, unit-tested.
 */
public final class LandingDetector {
    public enum Kind { JUMP, FALL }

    /** Ticks in the air before a landing can count (a hop over a crack is not a landing). */
    static final int MIN_AIR_TICKS = 3;

    private boolean wasOnGround = true, tracking;
    private double groundY, takeoffY, peakY;
    private int airTicks;
    private boolean jumped;

    /**
     * One tick. {@code excluded} is true while the player cannot land normally (water, lava, flying, climbing,
     * gliding, riding, spectator); {@code vy} is the vertical speed (blocks per tick). Returns what kind of landing
     * just happened, or null.
     */
    public Kind tick(boolean onGround, boolean excluded, double y, double vy,
                     boolean onJump, double minRise, boolean onFall, double minFall) {
        if (excluded) {
            tracking = false;
            wasOnGround = onGround;
            if (onGround) groundY = y;
            return null;
        }
        Kind out = null;
        if (!onGround) {
            if (wasOnGround || !tracking) {
                tracking = true;
                takeoffY = wasOnGround ? groundY : y;
                peakY = Math.max(y, takeoffY);
                airTicks = 0;
                jumped = vy > 0.1; // a jump leaves the ground going up; walking off an edge does not
            }
            airTicks++;
            peakY = Math.max(peakY, y);
        } else {
            if (!wasOnGround && tracking && airTicks >= MIN_AIR_TICKS) {
                double rise = peakY - takeoffY, drop = peakY - y;
                if (onJump && jumped && rise >= minRise) out = Kind.JUMP;
                else if (onFall && drop >= minFall) out = Kind.FALL;
            }
            tracking = false;
            groundY = y;
        }
        wasOnGround = onGround;
        return out;
    }

    /** Forgets the current jump (new world, teleport). */
    public void reset() {
        tracking = false;
        wasOnGround = true;
    }
}

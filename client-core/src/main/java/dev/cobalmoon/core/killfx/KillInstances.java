/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

/** The bookkeeping of a {@link KillInstance} the module needs (cancel, the one-time start hook). */
public final class KillInstances {
    private KillInstances() {}

    public static long cancelledAt(KillInstance k) { return k.cancelledAt; }

    public static void cancel(KillInstance k, long now) {
        if (k.cancelledAt == 0) k.cancelledAt = now;
    }

    public static void startOnce(KillInstance k) {
        if (k.started) return;
        k.started = true;
        k.effect.start(k);
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import dev.cobalmoon.core.killfx.effects.MeteorImpact;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KillEffectsTest {
    @Test
    void bodyPointsStayOnAPlayersBody() {
        for (int i = 0; i < 200; i++) {
            float[] p = KillEffectBase.bodyPoint((i * 37 % 100) / 100f, (i * 59 % 100) / 100f, (i * 71 % 100) / 100f, i * 13f);
            assertTrue(p[1] >= 0f && p[1] <= 1.95f, "height " + p[1]);
            assertTrue(Math.hypot(p[0], p[2]) <= 0.5f, "within the body's width");
        }
    }

    @Test
    void theMeteorLandsWithinTheEffect() {
        for (float d = 1.5f; d <= 4f; d += 0.5f) {
            for (float sp = 10; sp <= 60; sp += 10) {
                float t = MeteorImpact.impactTime(d, sp);
                assertTrue(t > 0.15f && t <= 0.15f + d * 0.5f + 1e-4f, "lands in time: " + t + " of " + d);
            }
        }
    }
}

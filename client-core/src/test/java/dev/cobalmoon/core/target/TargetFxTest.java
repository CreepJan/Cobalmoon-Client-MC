/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.target;

import dev.cobalmoon.core.target.TargetFx.Params;
import dev.cobalmoon.core.target.TargetFx.Quality;
import dev.cobalmoon.core.target.TargetFx.Style;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TargetFxTest {
    static Params params(Style s, Quality q) {
        return new Params(s, 0xFF4F7BFF, 0xFFD6E2FF, 0.85f, 0.5f, 1f, 0.15f, 1f, false, q,
                18, 2, 0.4f,
                TargetFx.PrismShape.DIAMOND, 0.09f, 0.014f, 1f, false,
                TargetFx.WaveShape.HEXAGON, 1.1f, 3, 0.7f, 1.6f, true,
                0.4f, 0.05f, 24, 1.2f, 0.45f,
                TargetFx.CrownSymbol.STARS, 0.07f, 3,
                TargetFx.ScanShape.LINE, TargetFx.ScanDirection.UP, 0.025f, 0.55f, false, 3f);
    }

    static TargetFx.Target target(float age) {
        TargetFx.Target t = new TargetFx.Target();
        t.x = 0;
        t.y = -1.6f;
        t.z = -4f; // in front of the camera
        t.age = age;
        t.fade = 1f;
        return t;
    }

    /** Draws and checks every quad: finite, inside a sane box around the target. */
    static int draw(TargetFx fx, Params p, TargetFx.Target t, double time) {
        int[] n = {0};
        int drawn = fx.draw(p, t, time, 0, 0, 0, (xyz, c0, c1, c2, c3) -> {
            for (float v : xyz) assertTrue(Float.isFinite(v));
            for (int k = 0; k < 4; k++) {
                assertTrue(Math.abs(xyz[k * 3] - t.x) < 4 && Math.abs(xyz[k * 3 + 2] - t.z) < 4, "near the target");
                assertTrue(xyz[k * 3 + 1] > t.y - 0.5f && xyz[k * 3 + 1] < t.y + t.height + 1.2f, "between its feet and above its head");
            }
            n[0]++;
        });
        assertEquals(n[0], drawn);
        return drawn;
    }

    @Test
    void everyStyleDrawsWithinItsBudget() {
        TargetFx fx = new TargetFx();
        for (Style s : Style.values()) {
            TargetFx.Target t = target(0.3f);
            if (s == Style.COMET) for (int i = 0; i < 30; i++) TargetFx.sampleComet(params(s, Quality.HIGH), t, i / 60.0, Math.sin(i / 10.0), -1.6, -4);
            int high = draw(fx, params(s, Quality.HIGH), t, s == Style.COMET ? 29 / 60.0 : 10.0);
            assertTrue(high > 0, s + " draws something");
            assertTrue(high < 1200, s + " stays small: " + high);
        }
    }

    @Test
    void lowQualityDrawsLessAndFadedDrawsNothing() {
        TargetFx fx = new TargetFx();
        int low = draw(fx, params(Style.ORBIT, Quality.LOW), target(1), 10);
        int high = draw(fx, params(Style.ORBIT, Quality.HIGH), target(1), 10);
        assertTrue(low < high, low + " < " + high);
        TargetFx.Target gone = target(1);
        gone.fade = 0f;
        assertEquals(0, draw(fx, params(Style.ORBIT, Quality.HIGH), gone, 10));
    }

    @Test
    void scanPlaysOnceUnlessRepeated() {
        TargetFx fx = new TargetFx();
        assertTrue(draw(fx, params(Style.SCAN, Quality.MEDIUM), target(0.25f), 1) > 0, "sweeping");
        assertEquals(0, draw(fx, params(Style.SCAN, Quality.MEDIUM), target(5f), 1), "done, not repeated");
    }

    @Test
    void wavesOnlyOnAcquireWhenNotRepeating() {
        TargetFx fx = new TargetFx();
        Params once = new Params(Style.WAVES, 0xFF4F7BFF, 0xFFD6E2FF, 0.85f, 0.5f, 1f, 0.15f, 1f, false, Quality.MEDIUM,
                18, 2, 0.4f, TargetFx.PrismShape.DIAMOND, 0.09f, 0.014f, 1f, false,
                TargetFx.WaveShape.CIRCLE, 1.1f, 3, 0.7f, 1.6f, false,
                0.4f, 0.05f, 24, 1.2f, 0.45f, TargetFx.CrownSymbol.STARS, 0.07f, 3,
                TargetFx.ScanShape.LINE, TargetFx.ScanDirection.UP, 0.025f, 0.55f, false, 3f);
        assertTrue(draw(fx, once, target(0.5f), 1) > 0);
        assertEquals(0, draw(fx, once, target(3f), 1), "one wave on acquiring, then nothing");
        assertTrue(draw(fx, params(Style.WAVES, Quality.MEDIUM), target(3f), 1) > 0, "repeating keeps going");
    }

    @Test
    void cometNeverExceedsItsCap() {
        TargetFx fx = new TargetFx();
        Params p = params(Style.COMET, Quality.HIGH);
        TargetFx.Target t = target(1);
        for (int i = 0; i < 400; i++) TargetFx.sampleComet(p, t, i / 120.0, Math.sin(i * 0.05), -1.6, -4);
        assertTrue(t.count <= TargetFx.COMET_CAP);
        int quads = draw(fx, p, t, 399 / 120.0);
        // 2 tails × (segments-1) × (3 strips + 2 halo)
        assertTrue(quads <= 2 * (TargetFx.COMET_CAP - 1) * 5, "capped: " + quads);
    }
}

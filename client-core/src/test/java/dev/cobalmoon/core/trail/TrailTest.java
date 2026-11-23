/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.trail;

import dev.cobalmoon.core.trail.TrailGeometry.ColorMode;
import dev.cobalmoon.core.trail.TrailGeometry.Params;
import dev.cobalmoon.core.trail.TrailGeometry.Style;
import dev.cobalmoon.core.trail.TrailGeometry.TrailShape;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TrailTest {
    private static final long S = 1_000_000_000L;

    // ---- the path ---------------------------------------------------------------------------------------------

    @Test
    void standingStillAddsNothing() {
        TrailPath p = new TrailPath();
        assertTrue(p.offer(0, 64, 0, 0, true));
        for (int i = 1; i < 500; i++) assertFalse(p.offer(0.001 * (i % 3), 64, 0, i * S / 60, true), "tiny jitter");
        assertEquals(1, p.size());
    }

    @Test
    void walkingAddsSamplesAndDistance() {
        TrailPath p = new TrailPath();
        for (int i = 0; i <= 100; i++) p.offer(i * 0.1, 64, 0, i * S / 60, true);
        assertEquals(101, p.size());
        assertEquals(10.0, p.dist(100), 1e-9);
        assertTrue(p.breakBefore(0));
        assertFalse(p.breakBefore(50));
    }

    @Test
    void teleportAndPausesBreakTheTrail() {
        TrailPath p = new TrailPath();
        p.offer(0, 64, 0, 0, true);
        p.offer(1, 64, 0, S / 10, true);
        p.offer(50, 64, 0, S / 5, true); // teleport
        assertTrue(p.breakBefore(2));
        p.breakHere(); // e.g. flying while flights are not shown
        p.offer(51, 64, 0, S / 4, true);
        assertTrue(p.breakBefore(3));
    }

    @Test
    void oldSamplesExpireAndTheCapHolds() {
        TrailPath p = new TrailPath();
        p.setCap(64);
        for (int i = 0; i < 500; i++) p.offer(i * 0.1, 64, 0, i * S / 100, true);
        assertEquals(64, p.size(), "never more than the cap");
        p.expire(500 * S / 100, S / 10);
        assertTrue(p.size() <= 11, "only the last tenth of a second: " + p.size());
        assertTrue(p.breakBefore(0));
        p.clear();
        assertEquals(0, p.size());
        p.setCap(1_000_000);
        assertEquals(TrailPath.HARD_CAP, p.cap());
    }

    // ---- the drawing --------------------------------------------------------------------------------------------

    private static Params params(Style s, ColorMode m) {
        return new Params(s, m, 0xFF4F7DFF, 0xFFAFC6FF, 3, 0.8f, 1.5f, 1.1f, 0.5f, 0.35f, 0.02f, 0.15f, 2f,
                8, 0.1f, 0.3f, 0.7f, 0.28f, TrailShape.STAR);
    }

    private static TrailPath curve(long now) {
        TrailPath p = new TrailPath();
        p.setCap(2048);
        for (int i = 0; i < 120; i++) {
            double s = i / 60.0;
            p.offer(Math.sin(s * 2) * 3, 64 + Math.max(0, Math.sin(s * 5)) * 0.5, s * 4, now - (long) ((2 - s) * S), true);
        }
        return p;
    }

    @Test
    void everyStyleDrawsFiniteQuadsUnderTheCap() {
        long now = 10 * S;
        TrailPath path = curve(now);
        for (Style st : Style.values()) {
            for (ColorMode m : ColorMode.values()) {
                int n = TrailGeometry.build(params(st, m), path, now, 0, 64, 8, 0, 70, -5, (q, a, b, c, d) -> {
                    for (float f : q) assertTrue(Float.isFinite(f));
                });
                assertTrue(n > 0 && n <= TrailGeometry.MAX_QUADS, st + " " + m + " " + n);
            }
        }
    }

    @Test
    void ribbonIsContinuous() {
        long now = 10 * S;
        List<float[]> quads = new ArrayList<>();
        TrailGeometry.build(params(Style.RIBBON, ColorMode.SOLID), curve(now), now, Double.NaN, 0, 0, 0, 70, -5,
                (q, a, b, c, d) -> quads.add(q.clone()));
        // only the ribbon pass is checked: skip the glow pass (the first half)
        int half = quads.size() / 2;
        for (int i = half + 1; i < quads.size(); i++) {
            float[] prev = quads.get(i - 1), cur = quads.get(i);
            // the end edge of one piece is the start edge of the next: no gaps, no overlaps
            assertArrayEquals(new float[]{prev[9], prev[10], prev[11]}, new float[]{cur[0], cur[1], cur[2]}, 1e-4f, "quad " + i);
            assertArrayEquals(new float[]{prev[6], prev[7], prev[8]}, new float[]{cur[3], cur[4], cur[5]}, 1e-4f, "quad " + i);
        }
        assertTrue(quads.size() > 200, "the curve is cut into short steps: " + quads.size());
    }

    @Test
    void fadesOutOverItsLife() {
        assertEquals(1f, TrailGeometry.visibility(0, 1.5f));
        assertEquals(0f, TrailGeometry.visibility(1, 1.5f));
        assertTrue(TrailGeometry.visibility(0.5f, 3f) < TrailGeometry.visibility(0.5f, 1f), "faster fade");
        Params p = params(Style.RIBBON, ColorMode.GRADIENT);
        assertNotEquals(TrailGeometry.colour(p, 0, 1, 0) & 0xFFFFFF, TrailGeometry.colour(p, 1, 1, 0) & 0xFFFFFF);
        long now = 10 * S;
        TrailPath old = new TrailPath();
        for (int i = 0; i < 50; i++) old.offer(i * 0.2, 64, 0, now - 5 * S, true); // all older than the 2 s life
        assertEquals(0, TrailGeometry.build(p, old, now, Double.NaN, 0, 0, 0, 70, 0, (q, a, b, c, d) -> {}));
    }

    @Test
    void footprintsAlternateAndStayOnTheGround() {
        long now = 10 * S;
        TrailPath p = new TrailPath();
        for (int i = 0; i <= 70; i++) p.offer(0, 64, i * 0.1, now - S + i * S / 100, true); // 7 blocks straight
        List<float[]> quads = new ArrayList<>();
        TrailGeometry.build(params(Style.FOOTSTEPS, ColorMode.SOLID), p, now, Double.NaN, 0, 0, 0, 70, 0,
                (q, a, b, c, d) -> quads.add(q.clone()));
        assertEquals(10 * 2, quads.size(), "7 blocks / 0.7 = 10 prints, sole and heel each");
        float firstSide = Math.signum(quads.get(0)[0]), secondSide = Math.signum(quads.get(2)[0]);
        assertEquals(-firstSide, secondSide, "left, right, left…");
        for (float[] q : quads) for (int k = 0; k < 4; k++) assertEquals(64.012f - 70f, q[k * 3 + 1], 1e-3f);
        TrailPath air = new TrailPath();
        for (int i = 0; i <= 70; i++) air.offer(0, 66, i * 0.1, now - S + i * S / 100, false);
        assertEquals(0, TrailGeometry.build(params(Style.FOOTSTEPS, ColorMode.SOLID), air, now, Double.NaN, 0, 0, 0, 70, 0,
                (q, a, b, c, d) -> {}), "no footprints in the air");
    }
}

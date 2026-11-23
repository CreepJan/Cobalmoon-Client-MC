/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.landing;

import dev.cobalmoon.core.landing.LandingDetector.Kind;
import dev.cobalmoon.core.landing.LandingGeometry.ColorMode;
import dev.cobalmoon.core.landing.LandingGeometry.Params;
import dev.cobalmoon.core.landing.LandingGeometry.Shape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LandingTest {
    // ---- detection ------------------------------------------------------------------------------------------

    /** Feeds a vanilla-like jump from y=64 back to {@code landY}. */
    private static Kind jump(LandingDetector d, double landY, boolean onFall) {
        Kind k = d.tick(true, false, 64, 0, true, 0.5, onFall, 3);
        assertNull(k);
        double y = 64, vy = 0.42;
        Kind last = null;
        for (int i = 0; i < 60; i++) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
            boolean ground = vy < 0 && y <= landY;
            if (ground) y = landY;
            last = d.tick(ground, false, y, vy, true, 0.5, onFall, 3);
            if (ground) return last;
        }
        return last;
    }

    @Test
    void jumpLandingCounts() {
        assertEquals(Kind.JUMP, jump(new LandingDetector(), 64, false));
        assertEquals(Kind.JUMP, jump(new LandingDetector(), 65, false), "jumping up onto a block is a jump");
    }

    @Test
    void standingWalkingAndSteppingDoNot() {
        LandingDetector d = new LandingDetector();
        for (int i = 0; i < 40; i++) assertNull(d.tick(true, false, 64 + (i % 2) * 0.5, 0, true, 0.5, true, 3), "on the ground");
        // walking off a slab: two ticks in the air, half a block down
        assertNull(d.tick(false, false, 63.9, -0.08, true, 0.5, true, 3));
        assertNull(d.tick(false, false, 63.6, -0.15, true, 0.5, true, 3));
        assertNull(d.tick(true, false, 63.5, 0, true, 0.5, true, 3));
    }

    @Test
    void fallsOnlyWhenAskedAndHighEnough() {
        LandingDetector d = new LandingDetector();
        d.tick(true, false, 70, 0, true, 0.5, true, 3);
        double y = 70, vy = 0;
        Kind k = null;
        for (int i = 0; i < 40 && k == null; i++) {
            vy = (vy - 0.08) * 0.98;
            y += vy;
            boolean ground = y <= 64;
            if (ground) y = 64;
            k = d.tick(ground, false, y, vy, true, 0.5, true, 3);
            if (ground) break;
        }
        assertEquals(Kind.FALL, k, "a 6 block drop");

        LandingDetector off = new LandingDetector();
        off.tick(true, false, 66, 0, true, 0.5, false, 3);
        off.tick(false, false, 65.9, -0.08, true, 0.5, false, 3);
        off.tick(false, false, 65.5, -0.2, true, 0.5, false, 3);
        off.tick(false, false, 64.8, -0.4, true, 0.5, false, 3);
        assertNull(off.tick(true, false, 64, 0, true, 0.5, false, 3), "falls are off");

        LandingDetector small = new LandingDetector();
        small.tick(true, false, 65, 0, true, 0.5, true, 3);
        small.tick(false, false, 64.9, -0.08, true, 0.5, true, 3);
        small.tick(false, false, 64.6, -0.2, true, 0.5, true, 3);
        small.tick(false, false, 64.2, -0.35, true, 0.5, true, 3);
        assertNull(small.tick(true, false, 64, 0, true, 0.5, true, 3), "one block down is only a change of level");
    }

    @Test
    void nothingInWaterOrFlying() {
        LandingDetector d = new LandingDetector();
        d.tick(true, false, 64, 0, true, 0.5, true, 3);
        d.tick(false, false, 64.4, 0.33, true, 0.5, true, 3);
        d.tick(false, true, 64.8, 0.2, true, 0.5, true, 3); // into water mid-jump
        d.tick(false, true, 64.5, -0.1, true, 0.5, true, 3);
        assertNull(d.tick(true, false, 64, 0, true, 0.5, true, 3));
    }

    @Test
    void jumpsCanBeTurnedOff() {
        LandingDetector d = new LandingDetector();
        d.tick(true, false, 64, 0, false, 0.5, false, 3);
        double y = 64, vy = 0.42;
        Kind k = null;
        for (int i = 0; i < 40; i++) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
            boolean ground = vy < 0 && y <= 64;
            if (ground) y = 64;
            k = d.tick(ground, false, y, vy, false, 0.5, false, 3);
            if (ground) break;
        }
        assertNull(k);
    }

    // ---- geometry -------------------------------------------------------------------------------------------

    private static Params params(Shape s) {
        return new Params(s, 0.3f, 1.8f, 0.7f, 2f, 0.06f, 4, 32, 24, 24, 0, 0.03f, ColorMode.GRADIENT,
                0xFF4F7DFF, 0xFFAFC6FF, 1f, 1.5f, 1f, 1.5f,
                LandingGeometry.Spin.ALTERNATE, 360, true, 8, 1.5f, LandingGeometry.TileStyle.OUTLINE, 1f);
    }

    @Test
    void everyShapeDrawsAndStaysUnderTheCap() {
        float[] view = {0, 0.6f, 0.8f};
        for (Shape s : Shape.values()) {
            int[] max = {0};
            for (float t = 0.01f; t < 0.7f; t += 0.03f) {
                int n = LandingGeometry.build(params(s), t, 7, 0f, null, view, (xyz, a, b, c, d) -> {
                    assertEquals(12, xyz.length);
                    for (float f : xyz) assertTrue(Float.isFinite(f));
                });
                assertTrue(n <= LandingGeometry.MAX_QUADS, s + " " + n);
                max[0] = Math.max(max[0], n);
            }
            assertTrue(max[0] > 10, s + " draws something");
        }
    }

    @Test
    void waveEndsAndStaysOnTheGround() {
        Params p = params(Shape.HEXAGON);
        assertEquals(0, LandingGeometry.build(p, 0.7f, 1, 0f, null, new float[]{0, 1, 0}, (xyz, a, b, c, d) -> fail()));
        assertEquals(0, LandingGeometry.build(p, -0.1f, 1, 0f, null, new float[]{0, 1, 0}, (xyz, a, b, c, d) -> fail()));
        // without sparkles and cubes, everything is flat at the chosen height
        Params flat = new Params(Shape.STAR, 0.3f, 1.8f, 0.7f, 2f, 0.06f, 2, 12, 0, 0, 30, 0.05f, ColorMode.SOLID,
                0xFF4F7DFF, 0, 1, 1, 0.5f, 1,
                LandingGeometry.Spin.NONE, 0, false, 6, 1.5f, LandingGeometry.TileStyle.FULL, 0f);
        LandingGeometry.build(flat, 0.2f, 3, 0f, null, new float[]{0, 1, 0}, (xyz, a, b, c, d) -> {
            for (int k = 0; k < 4; k++) assertEquals(0.05f, xyz[k * 3 + 1], 0.003f);
        });
        // and it never reaches further than the maximum radius (plus lines and glow)
        LandingGeometry.build(flat, 0.69f, 3, 0f, null, new float[]{0, 1, 0}, (xyz, a, b, c, d) -> {
            for (int k = 0; k < 4; k++) assertTrue(Math.hypot(xyz[k * 3], xyz[k * 3 + 2]) < 1.8f * 1.4f + 0.4f);
        });
    }

    @Test
    void timingAndColours() {
        assertEquals(0f, LandingGeometry.ease(0, 2), 1e-6f);
        assertEquals(1f, LandingGeometry.ease(1, 2), 1e-6f);
        assertTrue(LandingGeometry.ease(0.3f, 4) > LandingGeometry.ease(0.3f, 1), "faster speed grows sooner");
        assertEquals(0f, LandingGeometry.fade(0), 1e-6f);
        assertEquals(0f, LandingGeometry.fade(1), 1e-6f);
        assertTrue(LandingGeometry.fade(0.1f) > 0.8f);
        Params p = params(Shape.RING);
        int a = LandingGeometry.colour(p, 0, 1), b = LandingGeometry.colour(p, 1, 1);
        assertNotEquals(a & 0xFFFFFF, b & 0xFFFFFF, "gradient: two colours");
        assertEquals(0, LandingGeometry.colour(p, 0, 0) >>> 24, "no alpha, invisible");
        Params solid = new Params(Shape.RING, 0.3f, 1.8f, 0.7f, 2f, 0.06f, 1, 0, 0, 0, 0, 0.03f, ColorMode.SOLID,
                0xFF4F7DFF, 0xFFFF0000, 1, 1, 0, 1,
                LandingGeometry.Spin.NONE, 0, false, 6, 1.5f, LandingGeometry.TileStyle.FULL, 0f);
        assertEquals(LandingGeometry.colour(solid, 0, 1), LandingGeometry.colour(solid, 1, 1), "solid: one colour");
    }

    // ---- new shapes, spin and the ground wave ------------------------------------------------------------------

    @Test
    void sixPointedStarIsTwoTriangles() {
        var star = LandingGeometry.outline(Shape.STAR);
        assertEquals(2, star.size());
        for (var path : star) {
            assertEquals(3, path.pts().length);
            assertTrue(path.closed());
        }
        // one points up (−z), the other down (+z)
        assertEquals(-1f, star.get(0).pts()[0][1], 1e-5f);
        assertEquals(1f, star.get(1).pts()[0][1], 1e-5f);
    }

    @Test
    void everySymbolStaysInsideTheUnitCircle() {
        for (Shape s : Shape.values()) {
            var paths = LandingGeometry.outline(s);
            if (!s.symbol()) {
                assertNull(paths, s.name());
                continue;
            }
            assertFalse(paths.isEmpty(), s.name());
            for (var path : paths) {
                assertTrue(path.pts().length >= 2, s.name());
                for (float[] pt : path.pts()) assertTrue(Math.hypot(pt[0], pt[1]) <= 1.001, s + " " + pt[0] + "," + pt[1]);
            }
        }
    }

    private static Params spinning(LandingGeometry.Spin spin, boolean slow) {
        return new Params(Shape.HEXAGON, 0.3f, 1.8f, 1f, 2f, 0.06f, 2, 0, 0, 0, 0, 0.03f, ColorMode.SOLID,
                0xFF4F7DFF, 0, 1, 1, 0, 1, spin, 180, slow, 6, 1.5f, LandingGeometry.TileStyle.FULL, 0f);
    }

    @Test
    void spinModes() {
        assertEquals(0f, LandingGeometry.spinAngle(spinning(LandingGeometry.Spin.NONE, false), 0.5f, 0));
        float cw = LandingGeometry.spinAngle(spinning(LandingGeometry.Spin.CLOCKWISE, false), 0.5f, 0);
        float ccw = LandingGeometry.spinAngle(spinning(LandingGeometry.Spin.COUNTER_CLOCKWISE, false), 0.5f, 0);
        assertEquals(Math.toRadians(-90), cw, 1e-4);
        assertEquals(-cw, ccw, 1e-6f);
        var alt = spinning(LandingGeometry.Spin.ALTERNATE, false);
        assertEquals(-LandingGeometry.spinAngle(alt, 0.5f, 0), LandingGeometry.spinAngle(alt, 0.5f, 1), 1e-6f, "every other ring the other way");
        float slow = LandingGeometry.spinAngle(spinning(LandingGeometry.Spin.CLOCKWISE, true), 1f, 0);
        assertEquals(Math.toRadians(-90), slow, 1e-4, "slowing to a stop turns half as far");
        var wob = spinning(LandingGeometry.Spin.WOBBLE, false);
        for (float t = 0; t < 1f; t += 0.05f) assertTrue(Math.abs(LandingGeometry.spinAngle(wob, t, 0)) <= Math.toRadians(45) + 1e-6);
    }

    @Test
    void groundWaveLightsBlocksAsTheFrontPasses() {
        assertTrue(LandingGeometry.tileLight(3, 3, 1.5f, 0) > 0.99f, "on the front: full");
        assertTrue(LandingGeometry.tileLight(6, 3, 1.5f, 0) < 0.01f, "ahead: dark");
        assertTrue(LandingGeometry.tileLight(1, 3, 1.5f, 0.5f) > LandingGeometry.tileLight(1, 3, 1.5f, 0), "afterglow behind");
        Params p = new Params(Shape.GROUND_WAVE, 0.3f, 1.8f, 1.2f, 1.2f, 0.06f, 1, 0, 0, 0, 0, 0.03f, ColorMode.GRADIENT,
                0xFFFFFFFF, 0xFF9DB6FF, 0.6f, 1.2f, 0.4f, 1, LandingGeometry.Spin.NONE, 0, false, 8, 1.6f,
                LandingGeometry.TileStyle.OUTLINE, 0.3f);
        float[][] tiles = LandingGeometry.flatTiles(8);
        assertTrue(tiles.length > 150 && tiles.length < 260, "about π·8.5² blocks: " + tiles.length);
        int max = 0;
        for (float t = 0.02f; t < 1.2f; t += 0.05f) {
            int n = LandingGeometry.build(p, t, 1, 0f, tiles, new float[]{0, 1, 0}, (xyz, a, b, c, d) -> {
                for (int k = 0; k < 4; k++) assertEquals(0.009f, xyz[k * 3 + 1], 0.0021f, "flat on the block tops");
            });
            assertTrue(n <= LandingGeometry.MAX_QUADS);
            max = Math.max(max, n);
        }
        assertTrue(max > 40, "a good part of the ground lights up: " + max);
        // the block tops follow the terrain: a tile one block up is drawn one block up
        int[] seen = {0};
        LandingGeometry.build(p, 0.3f, 1, 0f, new float[][]{{1, 1, 0, 0}}, new float[]{0, 1, 0}, (xyz, a, b, c, d) -> {
            assertTrue(xyz[1] > 1f);
            seen[0]++;
        });
        assertTrue(seen[0] > 0);
    }
}

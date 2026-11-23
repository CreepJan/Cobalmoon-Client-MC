/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BrandHudTest {
    @Test
    void cannotBeTurnedOff() {
        BrandHud m = new BrandHud();
        m.setEnabled(true);
        m.setEnabled(false);
        assertTrue(m.isEnabled());
        m.toggle();
        assertTrue(m.isEnabled());
        assertTrue(m.badge().locked());
    }

    @Test
    void textStaysReadable() {
        int glass = BrandHud.GLASS_TOP & 0xFFFFFF;
        for (int c : new int[]{0xFF000000, 0xFF0A1440, 0xFF3D6BFF, 0xFF7F7F7F, 0xFFAFC6FF, 0x00FFFFFF}) {
            int out = BrandHud.readable(c);
            assertEquals(0xFF, out >>> 24, "opaque");
            assertTrue(BrandHud.contrast(out & 0xFFFFFF, glass) >= 4.5, Integer.toHexString(c));
        }
        assertEquals(0xFFAFC6FF, BrandHud.readable(0xFFAFC6FF), "a readable colour is kept as chosen");
    }

    @Test
    void otherElementsMoveBelowTheBadge() {
        int[] badge = {150, 3, 100, 15}; // x, y, w, h
        assertEquals(20, BrandHud.clearOf(badge, 160, 4, 80, 12, 240), "overlapping: just below");
        assertEquals(40, BrandHud.clearOf(badge, 160, 40, 80, 12, 240), "already below: unchanged");
        assertEquals(4, BrandHud.clearOf(badge, 2, 4, 60, 12, 240), "beside it: unchanged");
        assertEquals(5, BrandHud.clearOf(null, 160, 5, 80, 12, 240));
    }

    @Test
    void glowMovesSmoothlyAroundTheEdge() {
        float w = 100, h = 16;
        float p = BrandHud.perimeter(w, h);
        float[] prev = BrandHud.edgePoint(w, h, 0);
        assertArrayEquals(new float[]{8, 0}, prev, 1e-4f);
        for (float s = 0.5f; s <= p; s += 0.5f) {
            float[] pt = BrandHud.edgePoint(w, h, s);
            assertTrue(Math.hypot(pt[0] - prev[0], pt[1] - prev[1]) <= 0.51, "no jump at " + s);
            assertTrue(pt[0] >= -1e-3 && pt[0] <= w + 1e-3 && pt[1] >= -1e-3 && pt[1] <= h + 1e-3);
            prev = pt;
        }
        double a = BrandHud.phase(1_000_000_000L, 7), b = BrandHud.phase(1_016_000_000L, 7);
        assertTrue(b - a > 0 && b - a < 0.01, "one frame moves it a little");
        assertEquals(0f, BrandHud.breath(0), 1e-6f);
        assertEquals(1f, BrandHud.breath(0.5), 1e-6f);
    }

    @Test
    void crescentHasAHollowSide() {
        int s = 36;
        List<float[]> rows = BrandHud.crescent(s);
        assertEquals(s, rows.size());
        float[] mid = rows.get(s / 2);
        assertTrue(mid.length >= 2);
        assertTrue(mid[0] < 2, "left edge of the disc is filled");
        // the middle row is cut on the right: it ends well before the disc's right edge
        assertTrue(mid[mid.length - 1] < s - 4 || mid.length == 4);
        for (float[] r : rows) for (int i = 0; i + 1 < r.length; i += 2) assertTrue(r[i] <= r[i + 1] && r[i] >= -1e-3 && r[i + 1] <= s + 1e-3);
    }
}

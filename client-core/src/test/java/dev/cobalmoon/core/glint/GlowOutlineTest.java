package dev.cobalmoon.core.glint;

import dev.cobalmoon.core.modules.CustomGlint;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GlowOutlineTest {
    @Test
    void copiesCarryTheirMoveRingAndStrength() {
        for (int[] c : new int[][]{{0, 0, 0, 0}, {-12, 7, 3, 127}, {24, -24, 5, 64}, {-127, 127, 127, 1}}) {
            int[] back = GlowOutline.decode(GlowOutline.encode(c[0], c[1], c[2], c[3]));
            assertArrayEquals(c, back);
            int enc = GlowOutline.encode(c[0], c[1], c[2], c[3]);
            assertTrue((enc & 0xFFFF) < 32768 && (enc >>> 16) < 32768, "fits a signed short");
        }
    }

    @Test
    void ringsGoOutwardsEightCopiesEach() {
        int[] copies = GlowOutline.copies(3, 2, 1f, 0.5f);
        assertEquals(24, copies.length);
        Set<String> moves = new HashSet<>();
        int lastRing = 0;
        for (int i = 0; i < copies.length; i++) {
            int[] d = GlowOutline.decode(copies[i]);
            assertTrue(d[2] >= lastRing, "inner rings first");
            lastRing = d[2];
            assertEquals((d[2] + 1) * 2, Math.max(Math.abs(d[0]), Math.abs(d[1])), "whole screen pixels, one unit further per ring");
            assertTrue(moves.add(d[0] + "," + d[1]), "no copy drawn twice");
        }
        assertEquals(8, GlowOutline.copies(99, 1, 1f, 0f).length / GlowOutline.MAX_THICKNESS, "capped");
    }

    @Test
    void softnessFadesTheOuterRingsAndIntensityScales() {
        assertEquals(1f, GlowOutline.ringAlpha(2, 3, 0f, 1f), 1e-6f, "no softness: an even band");
        assertTrue(GlowOutline.ringAlpha(2, 3, 1f, 1f) < GlowOutline.ringAlpha(0, 3, 1f, 1f), "soft: fades outwards");
        assertTrue(GlowOutline.ringAlpha(0, 3, 0f, 0.4f) < GlowOutline.ringAlpha(0, 3, 0f, 1f));
        assertEquals(1f, GlowOutline.ringAlpha(0, 3, 0f, 2f), 1e-6f, "never above full");
    }

    @Test
    void pulseBreathesSlowly() {
        assertEquals(1f, GlowOutline.pulse(1234, 2, false), 1e-6f);
        assertEquals(1f, GlowOutline.pulse(0, 2, true), 1e-4f);
        assertEquals(0.45f, GlowOutline.pulse(1000, 2, true), 1e-3f, "half-way through the breath");
        for (long t = 0; t < 4000; t += 37) {
            float p = GlowOutline.pulse(t, 2, true);
            assertTrue(p >= 0.449f && p <= 1.0001f);
        }
    }

    @Test
    void glowResetLeavesTheGlintAlone() {
        CustomGlint g = new CustomGlint();
        g.main.speed.set(3.0);
        g.glow.arm.set(true);
        g.glow.thickness.set(5.0);
        g.glow.reset();
        assertFalse(g.glow.arm.get());
        assertEquals(2.0, g.glow.thickness.get(), 1e-9);
        assertEquals(3.0, g.main.speed.get(), 1e-9, "the glint keeps its settings");
        assertTrue(g.glow.settings().stream().allMatch(s -> g.settings().contains(s)), "saved with the profile");
    }
}

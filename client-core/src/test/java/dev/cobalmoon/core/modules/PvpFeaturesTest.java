/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.core.combat.HitStats;
import dev.cobalmoon.core.combat.InputTimeline;
import dev.cobalmoon.core.combat.InputTimeline.Kind;
import dev.cobalmoon.core.combat.InputTimeline.Lane;
import net.minecraft.client.CameraType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PvpFeaturesTest {
    private static final long MS = 1_000_000L;

    // ---- crosshair ---------------------------------------------------------------------------------------------

    @Test
    void everyShapeHasPixelsAndTheOutlineSurroundsIt() {
        boolean[] pattern = CrosshairModule.decode(CrosshairModule.defaultPattern());
        for (CrosshairModule.Style s : CrosshairModule.Style.values()) {
            int[] r = CrosshairModule.rects(s, 4, 2, 1, 1, 0, pattern, 1);
            int[] o = CrosshairModule.rects(s, 4, 2, 1, 1, 1, pattern, 1);
            assertTrue(r.length >= 4, s + " draws");
            assertTrue(area(o) > area(r), s + " outline is larger");
        }
    }

    @Test
    void crossIsSymmetricAndKeepsItsGap() {
        int[] r = CrosshairModule.rects(CrosshairModule.Style.CROSS, 4, 2, 1, 1, 0, new boolean[0], 1);
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        for (int i = 0; i < r.length; i += 4) { minX = Math.min(minX, r[i]); maxX = Math.max(maxX, r[i + 2]); }
        assertEquals(-6, minX);
        assertEquals(7, maxX, "right arm ends after pixel 6");
        for (int i = 0; i < r.length; i += 4) {
            boolean coversCentre = r[i] <= 0 && r[i + 2] > 0 && r[i + 1] <= 0 && r[i + 3] > 0;
            assertFalse(coversCentre, "the gap leaves the centre empty");
        }
    }

    private static int area(int[] r) {
        int a = 0;
        for (int i = 0; i < r.length; i += 4) a += (r[i + 2] - r[i]) * (r[i + 3] - r[i + 1]);
        return a;
    }

    @Test
    void drawingSurvivesTheProfile() {
        boolean[] g = new boolean[CrosshairModule.GRID * CrosshairModule.GRID];
        g[0] = g[17] = g[224] = true;
        assertArrayEquals(g, CrosshairModule.decode(CrosshairModule.encode(g)));
    }

    @Test
    void chargeColourEndsAtReady() {
        assertEquals(0xFF4ADE9B, CrosshairModule.chargeColour(0xFF8291B8, 0xFF4ADE9B, 1f));
        assertNotEquals(0xFF4ADE9B, CrosshairModule.chargeColour(0xFF8291B8, 0xFF4ADE9B, 0.3f));
    }

    @Test
    void presetsSetTheirValues() {
        CrosshairModule m = new CrosshairModule();
        m.apply(CrosshairModule.Preset.CRYSTAL);
        assertEquals(CrosshairModule.Style.CIRCLE_DOT, m.style());
        assertTrue(m.target.get());
        m.apply(CrosshairModule.Preset.BRIDGE);
        assertEquals(CrosshairModule.Style.DOT, m.style());
    }

    // ---- hit registration ---------------------------------------------------------------------------------------

    @Test
    void registrationDelaysAndMisses() {
        HitStats s = new HitStats();
        s.attack(1, 0, false, 1f);
        s.damaged(1, 60 * MS);
        assertEquals(60f, s.lastDelay(), 0.01f);
        s.attack(1, 100 * MS, false, 0.5f);
        s.damaged(1, 180 * MS);
        assertEquals(70f, s.average(10), 0.01f);
        assertEquals(0.5f, s.lastCharge(), 1e-6f);
        s.attack(2, 200 * MS, false, 1f); // never confirmed
        s.attack(3, 210 * MS, true, 1f);  // in immunity, never confirmed
        s.tick(2_000 * MS);
        assertEquals(2, s.registered());
        assertEquals(1, s.missed());
        assertEquals(1, s.immune());
        assertEquals(0.5f, s.registeredShare(), 1e-6f);
        s.damaged(9, 2_100 * MS); // someone else's hit: ignored
        assertEquals(2, s.registered());
    }

    @Test
    void spreadAndAccuracy() {
        HitStats s = new HitStats();
        for (int i = 0; i < 4; i++) {
            s.click();
            s.click();
            s.attack(1, i * 1000 * MS, false, 1);
            s.damaged(1, i * 1000 * MS + (50 + 20 * (i % 2)) * MS);
        }
        assertEquals(0.5f, s.accuracy(), 1e-6f);
        assertTrue(s.spread(10) > 9 && s.spread(10) < 13);
    }

    // ---- zoom and free look ------------------------------------------------------------------------------------

    @Test
    void zoomStaysWithinLimitsAndAimScales() {
        assertEquals(16, ZoomModule.clampZoom(40, 1.5, 16), 1e-9);
        assertEquals(1.5, ZoomModule.clampZoom(1.1, 1.5, 16), 1e-9);
        assertEquals(4 * 1.15, ZoomModule.stepZoom(4, 1, 1.15, false, 1.5, 16), 1e-9);
        assertEquals(4 / 1.15, ZoomModule.stepZoom(4, 1, 1.15, true, 1.5, 16), 1e-9, "inverted wheel");
        assertEquals(0.25, ZoomModule.scaleFor(4, 1), 1e-9, "4x zoom: a quarter of the speed");
        assertEquals(1, ZoomModule.scaleFor(4, 0), 1e-9);
    }

    @Test
    void freeLookLimitsAndViews() {
        assertEquals(30f, FreeLook.limitYaw(80, 0, 30), 1e-4f);
        assertEquals(-30f, FreeLook.limitYaw(-170, 0, 30), 1e-4f);
        assertEquals(170f, FreeLook.limitYaw(170, 0, 0), 1e-4f, "no limit");
        assertNull(FreeLook.wanted(FreeLook.Perspective.CURRENT));
        assertEquals(CameraType.THIRD_PERSON_FRONT, FreeLook.wanted(FreeLook.Perspective.THIRD_FRONT));
    }

    // ---- combat inputs ---------------------------------------------------------------------------------------

    @Test
    void techniquesAreRecognised() {
        InputTimeline t = new InputTimeline();
        var lim = InputTimeline.Limits.DEFAULT;
        t.key(Lane.W, true, 0);
        t.attack(1000 * MS);
        t.key(Lane.W, false, 1040 * MS);   // W-tap: let go 40 ms after the hit…
        t.key(Lane.W, true, 1160 * MS);    // …for 120 ms
        t.key(Lane.RMB, true, 1080 * MS);  // block-hit 80 ms after
        t.key(Lane.RMB, false, 1150 * MS);
        assertTrue(t.poll(1100 * MS, lim).isEmpty(), "not decided before the window closes");
        List<InputTimeline.Technique> found = t.poll(2000 * MS, lim);
        assertEquals(2, found.size());
        var w = found.stream().filter(x -> x.kind() == Kind.W_TAP).findFirst().orElseThrow();
        assertEquals(40f, w.delayMs(), 0.01f);
        assertEquals(120f, w.durationMs(), 0.01f);
        assertTrue(found.stream().anyMatch(x -> x.kind() == Kind.BLOCK_HIT));
        assertEquals(1, t.total(Kind.W_TAP));
    }

    @Test
    void sTapAndJumpReset() {
        InputTimeline t = new InputTimeline();
        var lim = InputTimeline.Limits.DEFAULT;
        t.attack(1000 * MS);
        t.key(Lane.S, true, 1050 * MS);
        t.key(Lane.S, false, 1150 * MS);
        t.hurt(3000 * MS);
        t.key(Lane.JUMP, true, 3030 * MS);
        var found = t.poll(5000 * MS, lim);
        assertTrue(found.stream().anyMatch(x -> x.kind() == Kind.S_TAP && Math.abs(x.durationMs() - 100) < 0.1));
        assertTrue(found.stream().anyMatch(x -> x.kind() == Kind.JUMP_RESET && Math.abs(x.delayMs() - 30) < 0.1));
    }

    @Test
    void lateOrHeldInputsAreNotTechniques() {
        InputTimeline t = new InputTimeline();
        var lim = InputTimeline.Limits.DEFAULT;
        t.key(Lane.W, true, 0);
        t.attack(1000 * MS);
        t.key(Lane.W, false, 1900 * MS); // far too late
        t.key(Lane.W, true, 2000 * MS);
        t.hurt(3000 * MS);
        t.key(Lane.JUMP, true, 3500 * MS); // too late for a jump reset
        assertTrue(t.poll(9000 * MS, lim).isEmpty());
    }

    // ---- items ------------------------------------------------------------------------------------------------

    @Test
    void itemListsAndCooldownSeconds() {
        assertEquals(List.of("minecraft:ender_pearl", "@blocks", "minecraft:golden_apple"),
                PvpItems.ids("ender_pearl, @blocks,minecraft:golden_apple ender_pearl"));
        assertEquals(1.0f, PvpItems.secondsLeft(0.5f, 0.55f, 0.1f), 1e-4f, "falling 0.5/s: one second left");
        assertTrue(Float.isNaN(PvpItems.secondsLeft(0.5f, 0.5f, 0.1f)), "unknown until it falls");
    }
}

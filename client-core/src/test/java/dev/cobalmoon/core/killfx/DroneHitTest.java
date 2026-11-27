/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DroneHitTest {
    @Test
    void timelineFitsTheDuration() {
        var tl = DroneHit.Timeline.of(3.2f, 14, 18);
        assertTrue(tl.impact() > DroneHit.LAUNCH && tl.impact() < 3.2f - 0.5f);
        assertTrue(tl.blast() >= 0.3f && tl.impact() + tl.blast() <= 3.2f + 1e-4f);
        var slow = DroneHit.Timeline.of(2f, 30, 6); // far and slow: squeezed into the duration
        assertTrue(slow.impact() <= 2f - 0.6f + 1e-4f, "the drone always arrives in time: " + slow);
    }

    @Test
    void runSpeedsUpThenStaysSteady() {
        assertEquals(0f, DroneHit.runDistance(0.05f, 5), 1e-6);
        float a = DroneHit.runDistance(1.0f, 5), b = DroneHit.runDistance(1.5f, 5);
        assertEquals(2.5f, b - a, 1e-4, "5 blocks a second once running");
        assertTrue(DroneHit.runDistance(0.2f, 5) < 5 * 0.08f, "starts slowly");
    }

    @Test
    void runsAwayFromWhereItFaced() {
        // yaw 0 faces +z, so it runs towards -z
        var s = new KillSnapshot(1, "x", 0, 64, 0, 0f, 0, 0, null, false, null, null);
        double[] d = DroneHit.runDirection(s, 10, 10);
        assertEquals(0, d[0], 1e-9);
        assertEquals(-1, d[1], 1e-9);
        var east = new KillSnapshot(1, "x", 0, 64, 0, -90f, 0, 0, null, false, null, null); // faces +x
        assertEquals(-1, DroneHit.runDirection(east, 0, 0)[0], 1e-9);
    }

    @Test
    void randomIsStableAndInRange() {
        var k = new KillInstance(KillSnapshot.neutral(0, 0, 0, 0, null, null), null, 0, 12345);
        for (int i = 0; i < 100; i++) {
            float r = k.random(i);
            assertTrue(r >= 0f && r < 1f);
            assertEquals(r, k.random(i), "the same every frame");
        }
        assertTrue(k.once(1));
        assertFalse(k.once(1), "a moment fires once");
    }

    @Test
    void fireCoolsToSmokeAndFades() {
        int hot = DroneHit.fireGlow(0f, 0xFFFFD27A), mid = DroneHit.fireGlow(0.4f, 0xFFFFD27A), old = DroneHit.fireGlow(0.9f, 0xFFFFD27A);
        assertEquals(255, hot >>> 24, "born opaque");
        assertTrue(((hot >> 16) & 0xFF) > 240 && (hot & 0xFF) > 200, "white-hot at first");
        assertTrue(((mid >> 16) & 0xFF) > ((mid >> 8) & 0xFF), "orange-red in the middle");
        assertTrue((old >>> 24) < 80, "burnt out at the end");
        assertEquals(0, DroneHit.fireGlow(1f, 0xFFFFD27A) >>> 24);
    }

    @Test
    void piecesLandOnTheGround() {
        float t = DroneHit.groundTime(1.1f, 4f);
        assertEquals(0f, 1.1f + 4f * t - 4.9f * t * t, 1e-3, "at ground height when it lands");
        assertTrue(t > 0.8f);
    }
}

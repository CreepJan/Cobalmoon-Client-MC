package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MotionBlurTest {
    @Test
    void zeroMeansNoBlend() {
        assertEquals(0f, MotionBlur.keep(0, 1 / 60.0));
        assertEquals(0, MotionBlur.trailMs(0));
    }

    @Test
    void sameTrailAtAnyFrameRate() {
        // after 1/30 s, what is left of an image must not depend on whether that was 2 frames or 4
        double s = 0.4;
        double at60 = Math.pow(MotionBlur.keep(s, 1 / 60.0), 2);
        double at120 = Math.pow(MotionBlur.keep(s, 1 / 120.0), 4);
        assertEquals(at60, at120, 1e-4);
    }

    @Test
    void neverBuildsUpIntoGhosts() {
        assertTrue(MotionBlur.keep(1, 1 / 1000.0) <= MotionBlur.MAX_KEEP, "capped even at very high frame rates");
        assertTrue(MotionBlur.trailMs(1) < 400, "at most a short trail: " + MotionBlur.trailMs(1));
    }

    @Test
    void strongerIsLonger() {
        assertTrue(MotionBlur.trailMs(0.2) < MotionBlur.trailMs(0.5));
        assertTrue(MotionBlur.trailMs(0.5) < MotionBlur.trailMs(1));
    }

    @Test
    void offByDefaultModerateStrength() {
        MotionBlur m = new MotionBlur();
        assertFalse(m.enabledByDefault());
        assertEquals(35, m.percent());
        assertEquals("moderate", m.describe());
        m.setPercent(140);
        assertEquals(100, m.percent());
    }
}

package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FreeLookTest {
    @Test
    void easeStartsAndEndsGently() {
        assertEquals(0f, FreeLook.ease(0f));
        assertEquals(1f, FreeLook.ease(1f));
        assertEquals(0.5f, FreeLook.ease(0.5f), 1e-6);
        assertTrue(FreeLook.ease(0.1f) < 0.1f, "slow at the start");
        assertEquals(1f, FreeLook.ease(3f), "clamped");
    }

    @Test
    void yawGlidesTheShortWayRound() {
        assertEquals(185f, FreeLook.lerpAngle(170f, -160f, 0.5f, true), 1e-4, "170 to -160 is +30 degrees, not -330");
        assertEquals(-10f, FreeLook.lerpAngle(10f, -30f, 0.5f, true), 1e-4);
        assertEquals(0f, FreeLook.lerpAngle(-60f, 60f, 0.5f, false), 1e-4, "pitch never wraps");
    }

    @Test
    void offByDefaultHoldModeAndLeftAlt() {
        FreeLook f = new FreeLook();
        assertFalse(f.enabledByDefault());
        assertEquals("HOLD", f.modeName());
        assertFalse(FreeLook.capturing());
        assertFalse(f.setting("return_time").isHidden());
        f.setting("smooth_return").fromJson(false);
        assertTrue(f.setting("return_time").isHidden());
    }
}

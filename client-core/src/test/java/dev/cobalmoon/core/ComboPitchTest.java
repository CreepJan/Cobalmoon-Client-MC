package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.VisualModules.Hitsounds;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ComboPitchTest {
    @Test
    void firstHitPlaysAtTheBasePitch() {
        assertEquals(1.0f, Hitsounds.comboPitch(1.0f, 1, 0.06f, 2.0f), 1e-6);
        assertEquals(1.0f, Hitsounds.comboPitch(1.0f, 0, 0.06f, 2.0f), 1e-6);
    }

    @Test
    void eachHitInARowRaisesThePitch() {
        assertEquals(1.06f, Hitsounds.comboPitch(1.0f, 2, 0.06f, 2.0f), 1e-6);
        assertEquals(1.30f, Hitsounds.comboPitch(1.0f, 6, 0.06f, 2.0f), 1e-6);
    }

    @Test
    void neverAboveTheMaximum() {
        assertEquals(1.5f, Hitsounds.comboPitch(1.0f, 40, 0.06f, 1.5f), 1e-6);
        // a maximum below the base never lowers the sound
        assertEquals(1.25f, Hitsounds.comboPitch(1.25f, 10, 0.06f, 1.0f), 1e-6);
    }
}

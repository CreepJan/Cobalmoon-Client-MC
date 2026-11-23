/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.core.trail.TrailGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TrailsTest {
    @Test
    void presetsAreRememberedAndEditable() {
        Trails t = new Trails();
        for (Trails.Preset p : Trails.Preset.values()) {
            if (p == Trails.Preset.CUSTOM) continue;
            t.apply(p);
            assertEquals(p, t.selectedPreset());
            assertTrue(t.presetUnchanged(), p.name());
        }
        t.apply(Trails.Preset.NEON_TRAIL);
        assertEquals(TrailGeometry.Style.LINE, t.params().style());
        t.life.set(3.0);
        assertFalse(t.presetUnchanged(), "edited");
        assertEquals(Trails.Preset.NEON_TRAIL, t.selectedPreset(), "still remembered as the starting point");
        assertEquals("NEON_TRAIL", t.preset.toJson(), "saved with the profile");
    }

    @Test
    void onlyTheStylesOwnOptionsShow() {
        Trails t = new Trails();
        t.apply(Trails.Preset.FOOTSTEPS);
        assertFalse(t.stepSpacing.isHidden());
        assertTrue(t.density.isHidden());
        assertTrue(t.widthStart.isHidden());
        assertTrue(t.height.isHidden(), "footprints are on the ground");
        t.apply(Trails.Preset.STARDUST);
        assertFalse(t.density.isHidden());
        assertTrue(t.stepSpacing.isHidden());
        t.apply(Trails.Preset.NEON_TRAIL);
        assertTrue(t.primary.isHidden(), "rainbow: no main colour");
        assertFalse(t.rainbowSpeed.isHidden());
    }

    @Test
    void eachMovementCanBeTurnedOff() {
        assertEquals(Trails.Motion.FLY, Trails.motion(true, false, true));
        assertEquals(Trails.Motion.JUMP, Trails.motion(false, false, true));
        assertEquals(Trails.Motion.SPRINT, Trails.motion(false, true, true));
        assertEquals(Trails.Motion.WALK, Trails.motion(false, true, false));
        Trails t = new Trails();
        t.onJump.set(false);
        assertFalse(t.shows(Trails.Motion.JUMP));
        assertTrue(t.shows(Trails.Motion.WALK));
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.core.landing.LandingGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LandingFxTest {
    @Test
    void presetsApplyAndStayEditable() {
        LandingFx m = new LandingFx();
        for (LandingFx.Preset p : LandingFx.Preset.values()) {
            m.apply(p);
            assertEquals(p, m.matching(), p.name());
        }
        m.apply(LandingFx.Preset.STAR_IMPACT);
        assertEquals(LandingGeometry.Shape.STAR, m.params().shape());
        m.maxRadius.set(2.5);
        assertNull(m.matching(), "an edited value: custom");
        assertEquals(2.5f, m.params().maxRadius(), 1e-6f);
    }

    @Test
    void onlyMeaningfulSettingsShow() {
        LandingFx m = new LandingFx();
        m.apply(LandingFx.Preset.BLOCK_BURST);
        assertTrue(m.rings.isHidden(), "cubes have no rings");
        assertFalse(m.blocks.isHidden());
        m.apply(LandingFx.Preset.COBALT_RING);
        assertFalse(m.rings.isHidden());
        assertTrue(m.blocks.isHidden());
        m.sparkles.set(false);
        assertTrue(m.sparkleCount.isHidden());
        assertEquals(0, m.params().sparkles(), "sparkles off: none drawn");
        m.colorMode.set(LandingGeometry.ColorMode.SOLID);
        assertTrue(m.secondary.isHidden());
    }

    @Test
    void atMostThreeWaves() {
        LandingFx m = new LandingFx();
        for (int i = 0; i < 10; i++) m.trigger(i, 64, 0);
        assertEquals(LandingFx.MAX_WAVES, m.activeWaves());
        assertEquals(10, m.landings());
    }
}

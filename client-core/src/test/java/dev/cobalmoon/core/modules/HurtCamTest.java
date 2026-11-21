/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HurtCamTest {
    @Test
    void offKeepsMinecraftsOption() {
        HurtCam m = new HurtCam();
        assertEquals(0.4, HurtCam.tilt(0.4));
        assertEquals(90f, HurtCam.direction(90f));
        assertTrue(HurtCam.shakeHand());
        assertTrue(HurtCam.deathRoll());
        assertFalse(m.isEnabled());
    }

    @Test
    void onUsesItsOwnSettings() {
        HurtCam m = new HurtCam();
        m.setEnabled(true);
        assertEquals(1.0, HurtCam.tilt(0.4), 1e-9, "default intensity equals Minecraft's default");
        m.intensity.set(0.5);
        assertEquals(0.5, HurtCam.tilt(1.0), 1e-9);
        m.classic.set(true);
        assertEquals(0f, HurtCam.direction(90f));
        m.disable.set(true);
        assertEquals(0.0, HurtCam.tilt(1.0));
        assertFalse(HurtCam.shakeHand());
        assertTrue(m.intensity.isHidden());
        m.setEnabled(false);
    }
}

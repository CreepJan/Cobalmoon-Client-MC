/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MenuBlurTest {
    @Test
    void offIsVanilla() {
        MenuBlur m = new MenuBlur();
        assertFalse(m.isEnabled());
        assertFalse(MenuBlur.handles(MenuBlur.Kind.CONTAINER));
        assertTrue(MenuBlur.blursClientMenu(), "the client menu kept its blur before the module existed");
        assertEquals(MenuBlur.CLIENT_MENU_TINT, MenuBlur.color(MenuBlur.Kind.CLIENT_MENU));
        assertEquals(7, MenuBlur.radius(7), "Minecraft's own option is used");
    }

    @Test
    void lowCostNeverBlurs() {
        MenuBlur m = new MenuBlur();
        m.setEnabled(true);
        assertTrue(MenuBlur.blurs(MenuBlur.Kind.CONTAINER));
        m.lowCost.set(true);
        assertFalse(MenuBlur.blurs(MenuBlur.Kind.CONTAINER));
        assertFalse(MenuBlur.blurs(MenuBlur.Kind.PAUSE));
        assertFalse(MenuBlur.blursClientMenu());
        assertTrue(m.strength.isHidden());
        m.setEnabled(false);
    }

    @Test
    void perKindSwitches() {
        MenuBlur m = new MenuBlur();
        m.setEnabled(true);
        m.containers.set(false);
        assertFalse(MenuBlur.blurs(MenuBlur.Kind.CONTAINER));
        assertTrue(MenuBlur.blurs(MenuBlur.Kind.PAUSE));
        assertEquals(0x6F000000, MenuBlur.color(MenuBlur.Kind.CONTAINER));
        m.setEnabled(false);
    }
}

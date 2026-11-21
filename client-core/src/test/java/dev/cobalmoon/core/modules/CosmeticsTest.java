/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CosmeticsTest {
    @Test
    void offIsMinecraft() {
        Cosmetics m = new Cosmetics();
        assertEquals(1f, Cosmetics.capeMotion());
        assertTrue(Cosmetics.trims());
        m.setEnabled(true);
        m.trims.set(false);
        m.capeMotion.set(0.5);
        assertFalse(Cosmetics.trims());
        assertEquals(0.5f, Cosmetics.capeMotion());
        m.setEnabled(false);
    }
}

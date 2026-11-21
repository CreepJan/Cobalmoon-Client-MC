/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class F3DisplayTest {
    @Test
    void splitsLabelAndValue() {
        assertEquals(4, F3Display.split("XYZ: 1 2 3"));
        assertEquals(-1, F3Display.split("Minecraft 26.3"));
    }

    @Test
    void offIsVanilla() {
        new F3Display();
        assertEquals(1f, F3Display.scale());
        assertEquals(0x90505050, F3Display.background(0x90505050));
        assertFalse(F3Display.shadow(false));
        assertFalse(F3Display.twoColors());
    }
}

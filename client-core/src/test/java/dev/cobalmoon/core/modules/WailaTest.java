/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WailaTest {
    @Test
    void breakTimeFromProgress() {
        assertEquals("cobalmoon.waila.break_never", Waila.breakText(-1f, 0f, false));
        assertEquals("cobalmoon.waila.break_instant", Waila.breakText(0f, 1.5f, false));
        assertEquals("cobalmoon.waila.break_instant", Waila.breakText(50f, 0.001f, true), "creative breaks at once");
        assertEquals(31, Waila.breakTicks(1f / 30.5f));
        assertEquals(30, Waila.breakTicks(1f / 30f));
    }

    @Test
    void vanillaIsMinecraft() {
        assertEquals("Minecraft", Waila.modName("minecraft"));
    }
}

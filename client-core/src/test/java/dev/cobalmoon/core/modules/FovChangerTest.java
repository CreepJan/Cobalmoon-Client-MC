/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FovChangerTest {
    @Test
    void limits() {
        assertEquals(1.5f, FovChanger.clamp(3f));
        assertEquals(0.1f, FovChanger.clamp(0f));
        assertEquals(1f, FovChanger.clamp(Float.NaN));
    }

    @Test
    void smoothing() {
        new FovChanger();
        assertEquals(0.5f, FovChanger.smoothing(0.5f), "off: Minecraft's");
        float fast = FovChanger.smoothingFor(0.05), slow = FovChanger.smoothingFor(1);
        assertTrue(fast > slow);
        assertTrue(slow > 0 && fast <= 1);
    }
}

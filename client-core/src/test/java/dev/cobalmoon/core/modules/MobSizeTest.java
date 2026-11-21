/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MobSizeTest {
    @Test
    void sizesStayWithinLimits() {
        assertEquals(0.25f, MobSize.clamp(0.01));
        assertEquals(2.5f, MobSize.clamp(10));
        assertEquals(1.5f, MobSize.clamp(1.5));
        assertEquals(1f, MobSize.clamp(Double.NaN));
    }

    @Test
    void defaultsChangeNothing() {
        MobSize m = new MobSize();
        assertFalse(m.isEnabled());
        assertEquals(1f, m.selfScale());
        assertTrue(m.selfScale.isHidden(), "your size only with its switch on");
    }
}

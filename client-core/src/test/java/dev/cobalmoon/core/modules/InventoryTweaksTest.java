/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class InventoryTweaksTest {
    @Test
    void lockedSlotsRoundTrip() {
        assertEquals(Set.of(0, 8, 40), InventoryTweaks.parse("8, 0,40,x,99,-1"));
        assertEquals("0,8,40", InventoryTweaks.join(InventoryTweaks.parse("40,8,0")));
        assertTrue(InventoryTweaks.parse("").isEmpty());
    }

    @Test
    void searchIgnoresCase() {
        assertTrue(InventoryTweaks.matches("Diamond Sword", " sword"));
        assertFalse(InventoryTweaks.matches("Apple", "sword"));
    }

    @Test
    void shortNames() {
        assertEquals("Sh", InventoryTweaks.shortName("Sharpness"));
        assertEquals("Fi", InventoryTweaks.shortName("Fire Aspect"));
        assertEquals("Ve", InventoryTweaks.shortName("Velocidad"));
    }
}

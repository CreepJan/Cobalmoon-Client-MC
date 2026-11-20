package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShulkerTooltipsTest {
    @Test
    void defaultsAreSafe() {
        ShulkerTooltips m = new ShulkerTooltips();
        assertFalse(m.isEnabled());
        assertEquals(ShulkerTooltips.Trigger.HOVER, m.trigger.get());
        assertEquals(ShulkerTooltips.Mode.NORMAL, m.mode.get());
        assertEquals(ShulkerTooltips.Style.VANILLA, m.style.get());
        assertTrue(m.background.isHidden(), "custom colours only with the custom style");
        m.style.set(ShulkerTooltips.Style.CUSTOM);
        assertFalse(m.background.isHidden());
        assertFalse(m.borderWidth.isHidden());
    }

    @Test
    void countsFitASlot() {
        assertEquals("64", ShulkerTooltips.shortCount(64));
        assertEquals("1.7k", ShulkerTooltips.shortCount(1728));
        assertEquals("12k", ShulkerTooltips.shortCount(11520));
    }

    @Test
    void sizeFollowsTheGrid() {
        var p = new ShulkerTooltips.Preview(java.util.Collections.nCopies(27, (net.minecraft.world.item.ItemStack) null),
                java.util.Collections.nCopies(27, null), 9, null);
        assertArrayEquals(new int[]{9 * 18 + 6, 3 * 18 + 6}, ShulkerTooltips.size(p, 0));
        var note = new ShulkerTooltips.Preview(java.util.List.of(), java.util.List.of(), 0, "x");
        assertArrayEquals(new int[]{50, 10}, ShulkerTooltips.size(note, 50));
    }
}

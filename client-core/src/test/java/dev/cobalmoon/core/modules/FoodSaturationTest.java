package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FoodSaturationTest {
    @Test
    void defaults() {
        FoodSaturation m = new FoodSaturation();
        assertFalse(m.isEnabled());
        assertTrue(m.hunger.get());
        assertTrue(m.saturation.get());
        assertFalse(m.health.get(), "the estimate is opt-in");
        assertTrue(m.natural.isHidden(), "natural regeneration only matters with the estimate");
        m.style.set(FoodSaturation.Style.TEXT);
        assertTrue(m.width.isHidden(), "text only has no indicator size");
    }

    @Test
    void values() {
        assertEquals(4, FoodSaturation.icons(8));
        assertEquals(3, FoodSaturation.icons(5), "an odd point is a half icon");
        assertEquals("2.4", FoodSaturation.num(2.4f));
        assertEquals("4", FoodSaturation.num(4.0f));
        assertEquals(6.4f, FoodSaturation.naturalHealth(9.6f), 1e-4, "1.5 saturation per health point");
        int c = FoodSaturation.dynamicColor(3, 0x80FFFFFF);
        assertTrue((c >>> 24) < 0x80 && (c & 0xFFFFFF) == 0xFFFFFF, "little food: paler background");
    }
}

package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TotemFeaturesTest {
    @Test
    void lifetimeRangeIsAlwaysValid() {
        assertArrayEquals(new int[]{60, 72}, TotemFeatures.lifeRange(60, 72));
        assertArrayEquals(new int[]{40, 90}, TotemFeatures.lifeRange(90, 40), "reversed values are used in order");
    }

    @Test
    void defaultsLookLikeMinecraft() {
        TotemFeatures t = new TotemFeatures();
        assertFalse(t.isEnabled());
        assertEquals(1, t.size.get());
        assertEquals(60, t.minLife.intValue());
        assertEquals(72, t.maxLife.intValue());
        assertTrue(t.animation.get());
        assertTrue(t.colorA.isHidden(), "colours only with custom colours on");
        assertFalse(t.lifeSwapped());
    }
}

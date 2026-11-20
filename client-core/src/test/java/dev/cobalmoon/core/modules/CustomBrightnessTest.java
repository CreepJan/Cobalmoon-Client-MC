package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CustomBrightnessTest {
    @Test
    void modes() {
        assertEquals(-1, CustomBrightness.percent(CustomBrightness.Mode.NORMAL, 400), "Normal = Minecraft's own value");
        assertEquals(1500, CustomBrightness.percent(CustomBrightness.Mode.FULLBRIGHT, 400));
        assertEquals(400, CustomBrightness.percent(CustomBrightness.Mode.CUSTOM, 400));
        assertEquals(1500, CustomBrightness.percent(CustomBrightness.Mode.CUSTOM, 9000), "custom stays in range");
    }

    @Test
    void offMeansVanilla() {
        new GammaUtils();
        CustomBrightness m = new CustomBrightness();
        assertFalse(m.isEnabled());
        assertEquals(0.5, CustomBrightness.gamma(0.5));
        assertEquals(0.2f, CustomBrightness.nightVision(0.2f));
    }
}

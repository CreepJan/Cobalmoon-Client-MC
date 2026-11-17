package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.AtmosphereModules.SkyColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AtmosphereTest {
    private static double lum(int rgb) {
        return 0.2126 * (rgb >> 16 & 0xFF) + 0.7152 * (rgb >> 8 & 0xFF) + 0.0722 * (rgb & 0xFF);
    }

    @Test
    void zeroStrengthKeepsTheSky() {
        assertEquals(0x78A7FF, SkyColor.tint(0x78A7FF, 0x3D6BFF, 0f));
    }

    @Test
    void nightStaysDark() {
        assertEquals(0x000000, SkyColor.tint(0x000000, 0xFF3D6B, 1f));
        assertTrue(lum(SkyColor.tint(0x0A0A14, 0xFF3D6B, 1f)) < 20);
    }

    @Test
    void fullStrengthTakesTheHueAndKeepsBrightness() {
        int out = SkyColor.tint(0x808080, 0xFF0000, 1f);
        assertTrue((out >> 16 & 0xFF) > (out >> 8 & 0xFF) + 0x60, Integer.toHexString(out)); // clearly red
        assertEquals(lum(0x808080), lum(out), 40);
    }
}

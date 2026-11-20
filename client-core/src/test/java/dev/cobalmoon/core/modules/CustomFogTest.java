package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CustomFogTest {
    @Test
    void blendKeepsVariationBelowFullOpacity() {
        assertEquals(0x808080, CustomFog.blend(0x808080, 0x00FF0000), "0% opacity: unchanged");
        assertEquals(0xFF0000, CustomFog.blend(0x808080, 0xFFFF0000), "100%: only the tint");
        int half = CustomFog.blend(0x000000, 0x80FFFFFF);
        assertTrue(((half >> 16) & 0xFF) > 120 && ((half >> 16) & 0xFF) < 135);
    }

    @Test
    void distancesStayWithinLimits() {
        var fog = new net.minecraft.client.renderer.fog.FogData();
        fog.environmentalStart = 10;
        fog.environmentalEnd = 100;
        fog.renderDistanceStart = 150;
        fog.renderDistanceEnd = 160;
        CustomFog.scale(fog, 5); // asks for x5, gets x2
        assertEquals(20, fog.environmentalStart, 1e-4);
        assertEquals(200, fog.environmentalEnd, 1e-4);
        assertEquals(159, fog.renderDistanceStart, 1e-4, "the far fog still ends where Minecraft ends it");
        assertEquals(160, fog.renderDistanceEnd, 1e-4);
    }
}

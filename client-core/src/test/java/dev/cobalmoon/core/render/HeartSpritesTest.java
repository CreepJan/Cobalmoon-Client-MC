package dev.cobalmoon.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HeartSpritesTest {
    @Test
    void recolourKeepsShadingShineAndAlpha() {
        int blue = 0xFF3060FF;
        assertEquals(0xFF3060FF, HeartSprites.recolor(0xFFFF0000, blue), "the bright red becomes the colour");
        int shadow = HeartSprites.recolor(0xFF800000, blue);
        assertTrue(((shadow & 0xFF)) < 0xFF && ((shadow & 0xFF)) > 0x60, "darker red: darker blue");
        assertEquals(0xFFFFFFFF, HeartSprites.recolor(0xFFFFFFFF, blue), "the white shine stays white");
        assertEquals(0x00000000, HeartSprites.recolor(0x00000000, blue), "transparent stays transparent");
        assertEquals(0x80, HeartSprites.recolor(0x80FF0000, blue) >>> 24, "alpha kept");
    }
}

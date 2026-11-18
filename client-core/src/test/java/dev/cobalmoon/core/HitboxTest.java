package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.Hitbox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HitboxTest {
    @Test
    void offByDefault() {
        assertFalse(new Hitbox().enabledByDefault());
    }

    @Test
    void colourAndOpacity() {
        Hitbox h = new Hitbox();
        h.setting("color").fromJson("#FF5B86FF");
        assertEquals(0xFF5B86FF, h.argb(0, 0));
        assertFalse(h.translucent());
        h.setting("opacity").fromJson(0.5);
        assertEquals(0x805B86FF, h.argb(0, 0));
        assertTrue(h.translucent(), "below full opacity it uses the translucent line buffer");
    }

    @Test
    void rainbowChangesOverTimeAndKeepsOpacity() {
        Hitbox h = new Hitbox();
        h.setting("rainbow").fromJson(true);
        h.setting("opacity").fromJson(0.5);
        int a = h.argb(0, 0), b = h.argb(0, 2_000_000_000L);
        assertNotEquals(a & 0xFFFFFF, b & 0xFFFFFF, "the hue moves");
        assertEquals(0x80, a >>> 24);
        assertFalse(h.setting("rainbow_speed").isHidden());
    }
}

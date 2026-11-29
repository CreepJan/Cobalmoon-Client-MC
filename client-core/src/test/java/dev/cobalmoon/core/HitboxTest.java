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

    @Test
    void stylesAndTheSettingsTheyShow() {
        Hitbox h = new Hitbox();
        assertTrue(h.drawsOutline() && !h.drawsFill(), "an outline by default, as before");
        assertTrue(h.setting("fill_color").isHidden());
        h.setting("style").fromJson("FILLED");
        assertTrue(h.drawsFill() && !h.drawsOutline());
        assertFalse(h.setting("fill_color").isHidden());
        assertTrue(h.setting("thickness").isHidden(), "no lines, no thickness");
        h.setting("style").fromJson("BOTH");
        assertTrue(h.drawsFill() && h.drawsOutline());
    }

    @Test
    void coloursForPlayersTeamsAndMobs() {
        Hitbox h = new Hitbox();
        h.setting("color").fromJson("#FF112233");
        h.setting("fill_color").fromJson("#40445566");
        h.setting("mob_color").fromJson("#FFAA0000");
        assertEquals(0xFF112233, h.baseColor(true, 0x00FF00, false), "team colour off: the chosen colour");
        assertEquals(0xFF112233, h.baseColor(false, null, false), "mobs share it until they get their own");
        h.setting("team_color").fromJson(true);
        assertEquals(0xFF00FF00, h.baseColor(true, 0x00FF00, false));
        assertEquals(0x4000FF00, h.baseColor(true, 0x00FF00, true), "the fill keeps its own transparency");
        assertEquals(0xFF112233, h.baseColor(true, null, false), "no team: the chosen colour");
        h.setting("separate_mobs").fromJson(true);
        assertEquals(0xFFAA0000, h.baseColor(false, null, false));
        assertEquals(0x40AA0000, h.baseColor(false, null, true));
    }

    @Test
    void fadesOnlyOverTheLastThird() {
        assertEquals(1f, Hitbox.fadeAt(100, 64, false), "off: never fades");
        assertEquals(1f, Hitbox.fadeAt(40, 60, true));
        assertEquals(0.625f, Hitbox.fadeAt(50, 60, true), 1e-4);
        assertEquals(0.25f, Hitbox.fadeAt(60, 60, true), 1e-4);
    }

    @Test
    void linesOnlyToWhatIsInView() {
        double[] axes = {0, 0, 1, 0, 1, 0}; // looking along +z, up +y
        double tan = Math.tan(Math.toRadians(35)); // 70 degrees of view
        assertTrue(Hitbox.onScreen(0, 0, 10, axes, tan, tan), "straight ahead");
        assertTrue(Hitbox.onScreen(5, 0, 10, axes, tan, tan), "a little to the side");
        assertFalse(Hitbox.onScreen(0, 0, -10, axes, tan, tan), "behind you: no line");
        assertFalse(Hitbox.onScreen(20, 0, 10, axes, tan, tan), "off the side of the screen");
        assertFalse(Hitbox.onScreen(0, 30, 10, axes, tan, tan), "above the screen");
    }

    @Test
    void lineSettingsShowWhenTheyApply() {
        Hitbox h = new Hitbox();
        assertTrue(h.setting("tracer_origin").isHidden());
        assertFalse(h.drawsLines() && !h.drawsOutline(), "lines off by default");
        h.setting("style").fromJson("FILLED");
        assertFalse(h.drawsLines());
        h.setting("tracers").fromJson(true);
        assertTrue(h.drawsLines(), "the line buffer is needed for the lines even with only a fill");
        assertFalse(h.setting("tracer_origin").isHidden());
        assertFalse(h.setting("thickness").isHidden(), "the lines have a thickness");
    }
}

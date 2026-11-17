package dev.cobalmoon.core;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.theme.DefaultTokens;
import dev.cobalmoon.core.render.Rainbow;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RgbTest {
    @Test
    void hsvPrimaries() {
        assertEquals(0xFF0000, Rainbow.rgb(0f, 1f, 1f));
        assertEquals(0x00FF00, Rainbow.rgb(1f / 3f, 1f, 1f));
        assertEquals(0x0000FF, Rainbow.rgb(2f / 3f, 1f, 1f));
        assertEquals(Rainbow.rgb(0f, 1f, 1f), Rainbow.rgb(1f, 1f, 1f)); // wraps around
    }

    @Test
    void hueTurnsSmoothlyOncePerCycle() {
        long second = 1_000_000_000L;
        assertEquals(0f, Rainbow.hue(0, 4f, 0), 1e-6);
        assertEquals(0.25f, Rainbow.hue(second, 4f, 0), 1e-6);
        assertEquals(0f, Rainbow.hue(4 * second, 4f, 0), 1e-5);
        // a small time step is a small hue step: no jumps
        assertTrue(Math.abs(Rainbow.hue(second + second / 60, 4f, 0) - Rainbow.hue(second, 4f, 0)) < 0.01f);
    }

    @Test
    void rgbSettingsSaveAndLoad() {
        HudLayout a = new HudLayout(Anchor.TOP_LEFT, 4, 4);
        a.rgb = true;
        a.rgbText = true;
        a.setRgbSpeed(3.3f);
        HudLayout b = new HudLayout(Anchor.TOP_LEFT, 0, 0);
        b.fromJson(a.toJson());
        assertTrue(b.rgb);
        assertTrue(b.rgbText);
        assertEquals(3.25f, b.rgbSpeed, 1e-6);
    }

    @Test
    void oldTurquoiseLayoutsBecomeCobalt() {
        HudLayout l = new HudLayout(Anchor.TOP_LEFT, 0, 0);
        l.fromJson(Map.of("accentColor", "#FF52E0D0"));
        assertEquals(DefaultTokens.ACCENT, l.accentColor);
        l.fromJson(Map.of("accentColor", "#FFFF8800")); // a colour the player chose stays
        assertEquals(0xFFFF8800, l.accentColor);
    }
}

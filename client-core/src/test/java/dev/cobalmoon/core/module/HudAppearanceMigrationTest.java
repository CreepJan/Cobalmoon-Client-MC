/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.module;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.hud.HudStyle;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HudAppearanceMigrationTest {
    static final class Box extends HudElement {
        Box() { super("box", "box", new HudLayout(Anchor.TOP_LEFT, 4, 4)); }

        @Override public int width(HudCanvas c, boolean preview) { return 10; }

        @Override public int height(HudCanvas c, boolean preview) { return 10; }

        @Override public void render(HudCanvas c, boolean preview) {}
    }

    /** A layout as saved before the shared appearance existed. */
    private static Map<String, Object> oldSave(HudLayout l) {
        Map<String, Object> m = new HashMap<>(l.toJson());
        for (String k : new String[]{"customStyle", "styleBase", "radius", "borderColor", "borderWidth", "shadowStrength",
                "shadowBlur", "font", "textScale", "padding", "lineSpacing", "iconSize", "animate"}) m.remove(k);
        return m;
    }

    @Test
    void untouchedLookFollowsTheNewSharedAppearance() {
        Box e = new Box();
        HudLayout saved = new HudLayout(Anchor.BOTTOM_RIGHT, 20, 30);
        saved.setScale(1.5f);
        ModuleManager.loadLayout(e, oldSave(saved));
        assertFalse(e.layout().customStyle, "default colours: follows the shared look");
        assertEquals(Anchor.BOTTOM_RIGHT, e.layout().anchor, "position kept");
        assertEquals(20, e.layout().offsetX);
        assertEquals(1.5f, e.layout().scale, 1e-6f, "scale kept");
    }

    @Test
    void changedColoursAreKeptAsItsOwnAppearance() {
        Box e = new Box();
        HudLayout saved = new HudLayout(Anchor.TOP_LEFT, 4, 4);
        saved.textColor = 0xFFFF0000;
        saved.background = false;
        ModuleManager.loadLayout(e, oldSave(saved));
        assertTrue(e.layout().customStyle, "the player's colours win");
        assertEquals(0xFFFF0000, e.layout().textColor);
        assertEquals(HudStyle.Base.MINIMAL, e.layout().ownStyle().base(), "no panel, as the player had it");
    }

    @Test
    void newSavesKeepTheirChoice() {
        Box e = new Box();
        HudLayout saved = new HudLayout(Anchor.TOP_LEFT, 4, 4);
        saved.textColor = 0xFFFF0000;
        saved.customStyle = false; // saved after the appearance existed: the choice is respected as is
        saved.radius = 9;
        saved.font = HudStyle.Font.MINECRAFT;
        ModuleManager.loadLayout(e, saved.toJson());
        assertFalse(e.layout().customStyle);
        assertEquals(9f, e.layout().radius, 1e-6f);
        assertEquals(HudStyle.Font.MINECRAFT, e.layout().font);
    }

    @Test
    void resetStyleOnlyResetsTheLook() {
        Box e = new Box();
        e.layout().customStyle = true;
        e.layout().radius = 11;
        e.layout().offsetX = 77;
        e.resetStyle();
        assertFalse(e.layout().customStyle);
        assertEquals(4f, e.layout().radius, 1e-6f);
        assertEquals(77, e.layout().offsetX, "position untouched");
    }
}

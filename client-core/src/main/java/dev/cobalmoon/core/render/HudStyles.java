/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.hud.HudStyle;
import dev.cobalmoon.core.modules.HudAppearance;

/**
 * Which appearance an element is drawn with: its own when it overrides the shared one, otherwise the shared HUD
 * Appearance, keeping what an element was made to look like on purpose (a warning's own accent, a see-through
 * inventory, an element that has no panel). Also holds the appearance and pixel density of the element being drawn,
 * for the styled-text helpers of {@link GuiCanvas} (render thread only).
 */
public final class HudStyles {
    private HudStyles() {}

    /** What a layout looks like when an element sets nothing of its own. */
    private static final HudLayout FACTORY = new HudLayout(Anchor.TOP_LEFT, 0, 0);

    private static HudStyle current = HudStyle.CLASSIC;
    private static float unitPixels = 0f;

    public static HudStyle current() { return current; }

    /** Real screen pixels per GUI unit of the element being drawn (0 = not set: the GUI scale is used). */
    public static float unitPixels() { return unitPixels; }

    /** Sets the appearance and pixel density for the element about to be measured or drawn; returns the previous appearance. */
    public static HudStyle begin(HudStyle s, float pixels) {
        HudStyle prev = current;
        current = s;
        unitPixels = pixels;
        return prev;
    }

    public static void end(HudStyle prev) {
        current = prev;
        unitPixels = 0f;
    }

    /** The appearance {@code e} is drawn with. Tested. */
    public static HudStyle resolve(HudElement e) {
        HudLayout l = e.layout();
        if (l.customStyle) return l.ownStyle();
        return adapt(HudAppearance.global(), e.defaultLayout());
    }

    /** The shared appearance, adjusted to what the element was designed with. Tested. */
    static HudStyle adapt(HudStyle g, HudLayout d) {
        HudStyle.Base base = d.background ? g.base() : HudStyle.Base.MINIMAL; // made without a panel: stays without
        int accent = d.accentColor != FACTORY.accentColor ? d.accentColor : g.accent(); // e.g. a warning's yellow
        int bg = g.background();
        if (d.backgroundColor != FACTORY.backgroundColor) {
            // an element made lighter (the inventory) stays as see-through; one made darker follows the shared panel
            int a = Math.min(bg >>> 24, d.backgroundColor >>> 24);
            bg = (a << 24) | (bg & 0xFFFFFF);
        }
        if (base == g.base() && accent == g.accent() && bg == g.background()) return g;
        return new HudStyle(base, g.radius(), bg, g.border(), g.borderWidth(), g.shadow(), g.shadowBlur(), g.text(),
                accent, g.font(), g.textScale(), g.textShadow(), g.padding(), g.lineSpacing(), g.iconSize(), g.animate());
    }
}

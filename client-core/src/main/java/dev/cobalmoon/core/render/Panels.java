/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import dev.cobalmoon.api.hud.HudStyle;
import dev.cobalmoon.core.title.RoundRect;

/**
 * Draws HUD panels in the shared appearance, in real screen pixels so corners and thin edges stay crisp at every GUI
 * scale: a soft drop shadow, the body (glass gradient, plain rounded or flat square), a faint top light for glass,
 * and the edge. Used by the HUD renderer for every element's panel and by elements that draw several boxes (keys).
 * Corners are the cached circle textures of {@link RoundRect}, so a panel is a handful of draws.
 */
public final class Panels {
    private Panels() {}

    /** Real pixels per GUI unit at the current pose. */
    public static float pixels(GuiCanvas c) {
        float gui;
        try {
            gui = (float) net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        } catch (Throwable t) {
            gui = 1f; // no window (unit tests)
        }
        return Math.max(1f, gui * c.poseScale());
    }

    /** A panel at (x, y), w × h GUI units, in {@code fill} (the style's background unless given), with the style's look. */
    public static void box(GuiCanvas c, int x, int y, int w, int h, HudStyle s, int fill) {
        if (w <= 0 || h <= 0 || s.base() == HudStyle.Base.MINIMAL) return;
        if (s.base() == HudStyle.Base.VANILLA) {
            c.fill(x, y, x + w, y + h, fill);
            return;
        }
        float k = pixels(c);
        c.push(x, y, 1f / k);
        try {
            int pw = Math.round(w * k), ph = Math.round(h * k);
            int r = Math.max(0, Math.min(Math.round(s.cornerRadius() * k), Math.min(pw, ph) / 2));
            if (s.shadow() > 0.01f) {
                int reach = Math.max(1, Math.round(s.shadowBlur() * k));
                RoundRect.glow(c, 0, Math.max(1, Math.round(k * 0.75f)), pw, ph, r, 0xFF000000, s.shadow() * 0.9f, reach);
            }
            if (s.base() == HudStyle.Base.COBALT_GLASS) {
                // glass: a touch lighter and bluer at the top, then a thin highlight along the top edge
                RoundRect.gradient(c, 0, 0, pw, ph, r, lift(fill, s.accent(), 0.10f), fill);
                int hl = Math.max(1, Math.round(k * 0.5f));
                if (pw > 2 * r) c.fill(r, hl, pw - r, hl + Math.max(1, Math.round(k * 0.4f)), ((fill >>> 24) / 5 << 24) | 0xFFFFFF);
            } else {
                RoundRect.fill(c, 0, 0, pw, ph, r, fill);
            }
            edge(c, pw, ph, r, s);
        } finally {
            c.pop();
        }
    }

    /** Only the edge of a panel (for elements whose body is drawn otherwise). */
    public static void ring(GuiCanvas c, int x, int y, int w, int h, HudStyle s, int color, float width) {
        if (w <= 0 || h <= 0 || width <= 0 || (color >>> 24) == 0) return;
        float k = pixels(c);
        c.push(x, y, 1f / k);
        try {
            int pw = Math.round(w * k), ph = Math.round(h * k);
            int r = Math.max(0, Math.min(Math.round(s.cornerRadius() * k), Math.min(pw, ph) / 2));
            int n = Math.max(1, Math.round(width));
            for (int i = 0; i < n; i++) RoundRect.ring(c, i, i, pw - 2 * i, ph - 2 * i, Math.max(0, r - i), color);
        } finally {
            c.pop();
        }
    }

    private static void edge(GuiCanvas c, int pw, int ph, int r, HudStyle s) {
        if (s.borderWidth() <= 0 || (s.border() >>> 24) == 0) return;
        int n = Math.max(1, Math.round(s.borderWidth()));
        for (int i = 0; i < n; i++) RoundRect.ring(c, i, i, pw - 2 * i, ph - 2 * i, Math.max(0, r - i), s.border());
    }

    /** {@code argb} moved {@code t} towards {@code toward}'s colour, keeping its alpha. Tested. */
    public static int lift(int argb, int toward, float t) {
        int out = argb & 0xFF000000;
        for (int sh = 0; sh <= 16; sh += 8) {
            int a = (argb >> sh) & 0xFF, b = (toward >> sh) & 0xFF;
            out |= Math.round(a + (b - a) * t) << sh;
        }
        return out;
    }
}

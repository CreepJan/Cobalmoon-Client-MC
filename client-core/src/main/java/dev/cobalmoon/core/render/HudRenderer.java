/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;

import java.util.function.Consumer;

/** Draws HUD elements according to their layout. Shared by the in-game HUD and the HUD editor. */
public final class HudRenderer {
    private HudRenderer() {}

    /** Screen-space rectangle of an element (scaled size). */
    public record Bounds(int x, int y, int w, int h) {
        public boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
        public int right() { return x + w; }
        public int bottom() { return y + h; }
    }

    public static Bounds bounds(HudElement e, GuiCanvas c, boolean preview) {
        HudLayout l = e.layout();
        int w = Math.max(1, Math.round(e.width(c, preview) * l.scale));
        int h = Math.max(1, Math.round(e.height(c, preview) * l.scale));
        int x = l.x(c.screenWidth(), w), y = l.y(c.screenHeight(), h);
        if (!e.locked()) y = dev.cobalmoon.core.modules.BrandHud.clearOf(dev.cobalmoon.core.modules.BrandHud.area(c), x, y, w, h, c.screenHeight());
        return new Bounds(x, y, w, h);
    }

    /** Draws one element; errors are reported instead of crashing the frame. */
    public static void render(HudElement e, GuiCanvas c, boolean preview, Consumer<Throwable> onError) {
        HudLayout l = e.layout();
        // RGB mode: elements read their colours from the layout, so swap in the rainbow colour for this draw
        // (works for every element, add-ons included) and put the saved colours back afterwards.
        int savedAccent = l.accentColor, savedText = l.textColor;
        try {
            Bounds b = bounds(e, c, preview);
            if (l.rgb) {
                // shifted by position so several RGB elements flow across the screen as one wave
                double offset = (b.x() + b.w() / 2.0) / Math.max(1, c.screenWidth()) * 0.35;
                l.accentColor = Rainbow.at(savedAccent, l.rgbSpeed, offset);
                if (l.rgbText) l.textColor = Rainbow.at(savedText, l.rgbSpeed, offset + 0.12);
            }
            float prevAlpha = c.setAlpha(c.alpha() * l.opacity);
            c.push(b.x(), b.y(), l.scale);
            try {
                if (l.background && e.supportsBackground()) {
                    c.fill(0, 0, e.width(c, preview), e.height(c, preview), l.backgroundColor);
                }
                e.render(c, preview);
            } finally {
                c.pop();
                c.setAlpha(prevAlpha);
            }
        } catch (Throwable t) {
            onError.accept(t);
        } finally {
            l.accentColor = savedAccent;
            l.textColor = savedText;
        }
    }
}

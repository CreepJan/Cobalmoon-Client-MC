/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.title;

import dev.cobalmoon.core.render.GuiCanvas;

/** Rounded rectangles, rings and soft glows drawn with plain fills (works the same on every Minecraft version). */
public final class RoundRect {
    private RoundRect() {}

    private static int inset(int r, int i) {
        double dy = r - i - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
    }

    /** Filled rectangle with corner radius {@code r}, built from one row per corner pixel. */
    public static void fill(GuiCanvas c, int x, int y, int w, int h, int r, int argb) {
        if (w <= 0 || h <= 0) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        for (int i = 0; i < r; i++) {
            int in = inset(r, i);
            c.fill(x + in, y + i, x + w - in, y + i + 1, argb);
            c.fill(x + in, y + h - i - 1, x + w - in, y + h - i, argb);
        }
        c.fill(x, y + r, x + w, y + h - r, argb);
    }

    /**
     * A one-pixel ring along the edge of a rounded rectangle, with nothing drawn inside, so it can sit on top
     * of a translucent fill without darkening it.
     */
    public static void ring(GuiCanvas c, int x, int y, int w, int h, int r, int argb) {
        if (w <= 2 || h <= 2) {
            fill(c, x, y, w, h, r, argb);
            return;
        }
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        // straight edges
        c.fill(x + r, y, x + w - r, y + 1, argb);
        c.fill(x + r, y + h - 1, x + w - r, y + h, argb);
        c.fill(x, y + r, x + 1, y + h - r, argb);
        c.fill(x + w - 1, y + r, x + w, y + h - r, argb);
        // corners: for each row, the outer edge minus the inner (radius - 1) edge
        for (int i = 0; i < r; i++) {
            int outer = inset(r, i);
            int inner = i == 0 ? r : (r - 1 > 0 ? inset(r - 1, i - 1) + 1 : outer + 1);
            inner = Math.max(outer + 1, Math.min(inner, r));
            c.fill(x + outer, y + i, x + inner, y + i + 1, argb);
            c.fill(x + w - inner, y + i, x + w - outer, y + i + 1, argb);
            c.fill(x + outer, y + h - i - 1, x + inner, y + h - i, argb);
            c.fill(x + w - inner, y + h - i - 1, x + w - outer, y + h - i, argb);
        }
    }

    /**
     * A soft halo around the rectangle: concentric rounded rectangles that fade out. {@code strength} 0..1
     * scales the opacity; the halo reaches {@code reach} pixels (5 by default).
     */
    public static void glow(GuiCanvas c, int x, int y, int w, int h, int r, int argb, float strength) {
        glow(c, x, y, w, h, r, argb, strength, 5);
    }

    public static void glow(GuiCanvas c, int x, int y, int w, int h, int r, int argb, float strength, int reach) {
        if (strength <= 0.01f) return;
        int rgb = argb & 0xFFFFFF;
        for (int i = reach; i >= 1; i--) {
            float fade = (reach - i + 1) / (float) (reach + 1);
            int a = Math.round(0x30 * fade * Math.min(1.5f, strength) * 5f / reach);
            if (a <= 0) continue;
            fill(c, x - i, y - i, w + 2 * i, h + 2 * i, r + i, (Math.min(255, a) << 24) | rgb);
        }
    }
}

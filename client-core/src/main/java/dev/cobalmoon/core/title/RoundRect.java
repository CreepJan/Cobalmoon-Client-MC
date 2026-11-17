/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.title;

import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.Corners;

/**
 * Rounded rectangles, rings, gradients and soft glows.
 *
 * <p>In the game the corners are small anti-aliased circle textures ({@link Corners}), so a rounded panel
 * costs 7 draws whatever its radius. Canvases without textures (unit tests) fall back to one fill per pixel
 * row, which gives the same shape.
 */
public final class RoundRect {
    private RoundRect() {}

    private static int inset(int r, int i) {
        double dy = r - i - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
    }

    private static boolean textured(GuiCanvas c, int r) {
        return r >= 2 && r <= Corners.MAX_RADIUS && c.canDrawTextures();
    }

    /** The four corners of a w x h box at (x, y), each an r x r quarter of the disc or ring texture. */
    private static void corners(GuiCanvas c, int x, int y, int w, int h, int r, boolean ring, int top, int bottom) {
        String tex = Corners.path(r, ring);
        int s = 2 * r;
        c.imageRegion(tex, x, y, r, r, 0, 0, r, r, s, s, top);
        c.imageRegion(tex, x + w - r, y, r, r, r, 0, r, r, s, s, top);
        c.imageRegion(tex, x, y + h - r, r, r, 0, r, r, r, s, s, bottom);
        c.imageRegion(tex, x + w - r, y + h - r, r, r, r, r, r, r, s, s, bottom);
    }

    /** Filled rectangle with corner radius {@code r}. */
    public static void fill(GuiCanvas c, int x, int y, int w, int h, int r, int argb) {
        if (w <= 0 || h <= 0) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        if (textured(c, r)) {
            corners(c, x, y, w, h, r, false, argb, argb);
            c.fill(x + r, y, x + w - r, y + h, argb);
            c.fill(x, y + r, x + r, y + h - r, argb);
            c.fill(x + w - r, y + r, x + w, y + h - r, argb);
            return;
        }
        for (int i = 0; i < r; i++) {
            int in = inset(r, i);
            c.fill(x + in, y + i, x + w - in, y + i + 1, argb);
            c.fill(x + in, y + h - i - 1, x + w - in, y + h - i, argb);
        }
        c.fill(x, y + r, x + w, y + h - r, argb);
    }

    /** Rounded rectangle whose colour goes from {@code top} to {@code bottom} (ARGB). */
    public static void gradient(GuiCanvas c, int x, int y, int w, int h, int r, int top, int bottom) {
        if (w <= 0 || h <= 0) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        if (textured(c, r)) {
            // corners take the colour of their middle row; the straight parts are true gradients
            float tTop = (r / 2f) / Math.max(1, h - 1), tBottom = (h - 1 - r / 2f) / Math.max(1, h - 1);
            corners(c, x, y, w, h, r, false, lerp(top, bottom, tTop), lerp(top, bottom, tBottom));
            c.gradient(x + r, y, x + w - r, y + h, top, bottom);
            float t1 = r / (float) Math.max(1, h - 1), t2 = (h - r) / (float) Math.max(1, h - 1);
            int a = lerp(top, bottom, t1), b = lerp(top, bottom, t2);
            c.gradient(x, y + r, x + r, y + h - r, a, b);
            c.gradient(x + w - r, y + r, x + w, y + h - r, a, b);
            return;
        }
        for (int i = 0; i < h; i++) {
            int in = i < r ? inset(r, i) : i >= h - r ? inset(r, h - 1 - i) : 0;
            float t = h == 1 ? 0f : i / (float) (h - 1);
            c.fill(x + in, y + i, x + w - in, y + i + 1, lerp(top, bottom, t));
        }
    }

    private static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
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
        if (textured(c, r)) {
            corners(c, x, y, w, h, r, true, argb, argb);
            return;
        }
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
        // At most 6 rings, however far the halo reaches: each step is wider and a little more transparent.
        int steps = Math.min(reach, 6);
        for (int s = steps; s >= 1; s--) {
            int i = Math.round(s * reach / (float) steps);
            float fade = (steps - s + 1) / (float) (steps + 1);
            int a = Math.round(0x30 * fade * Math.min(1.5f, strength) * 5f / steps);
            if (a <= 0) continue;
            fill(c, x - i, y - i, w + 2 * i, h + 2 * i, r + i, (Math.min(255, a) << 24) | rgb);
        }
    }
}

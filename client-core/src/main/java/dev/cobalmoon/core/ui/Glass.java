/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.ui;

import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;

import java.util.ArrayList;
import java.util.List;

/**
 * "Cobalt glass" look of the client menu: translucent night-blue panels over the blurred world, thin luminous
 * borders, cobalt accents and the Inter font. Everything here draws in real pixels (the menu pushes a
 * 1/guiScale transform), so borders are one physical pixel and text is crisp.
 */
public final class Glass {
    // Palette (ARGB). Text colours keep WCAG AA contrast on the darkest glass they sit on.
    public static final int WINDOW = 0xC20C1530;
    public static final int SIDEBAR = 0x5A1C3A8C;
    public static final int CARD = 0x6E182A5E;
    public static final int CARD_HOVER = 0x8C203A7C;
    public static final int FIELD = 0xA60A1226;
    public static final int DARK = 0xE60A1022;
    public static final int BORDER = 0x3DA9C1FF;
    public static final int BORDER_STRONG = 0x80A9C1FF;
    public static final int HIGHLIGHT = 0x22FFFFFF;
    public static final int TEXT = 0xFFEAF0FB;
    public static final int MUTED = 0xFFAFBCDD;
    public static final int FAINT = 0xFF8291B8;
    public static final int COBALT = 0xFF3D6BFF;
    public static final int COBALT_SOFT = 0xFF5B86FF;
    public static final int SKY = 0xFF9DB6FF; // light cobalt for highlights
    public static final int OK = 0xFF4ADE9B;
    public static final int WARN = 0xFFFFC86B;

    private Glass() {}

    /** A glass panel: translucent fill, a faint top highlight and a thin luminous border. */
    public static void panel(GuiCanvas c, int x, int y, int w, int h, int r, int fill) {
        RoundRect.fill(c, x, y, w, h, r, fill);
        c.fill(x + r, y + 1, x + w - r, y + 2, HIGHLIGHT);
        RoundRect.ring(c, x, y, w, h, r, BORDER);
    }

    public static void panel(GuiCanvas c, int x, int y, int w, int h, int r, int fill, int border) {
        RoundRect.fill(c, x, y, w, h, r, fill);
        RoundRect.ring(c, x, y, w, h, r, border);
    }

    /** An on/off switch; {@code t} is the eased position (0 off .. 1 on). */
    public static void toggle(GuiCanvas c, int x, int y, int w, int h, float t, boolean hover, boolean enabled) {
        int track = lerp(0xFF1B2547, COBALT, t);
        if (!enabled) track = withAlpha(track, 0x70);
        if (hover && enabled) RoundRect.glow(c, x, y, w, h, h / 2, COBALT, 0.35f + t * 0.4f, 3);
        RoundRect.fill(c, x, y, w, h, h / 2, track);
        RoundRect.ring(c, x, y, w, h, h / 2, t > 0.5f ? withAlpha(COBALT_SOFT, 0xAA) : BORDER_STRONG);
        int k = h - 6;
        int kx = Math.round(x + 3 + t * (w - k - 6));
        RoundRect.fill(c, kx, y + 3, k, k, k / 2, enabled ? 0xFFFFFFFF : 0xFFAAB4CC);
    }

    /** Slider track with the filled part in cobalt and a round knob. */
    public static void slider(GuiCanvas c, int x, int y, int w, int h, double value, boolean hover) {
        int th = Math.max(4, h / 4);
        int ty = y + (h - th) / 2;
        int filled = (int) Math.round(w * Math.max(0, Math.min(1, value)));
        RoundRect.fill(c, x, ty, w, th, th / 2, 0x66223563);
        if (filled > 0) RoundRect.fill(c, x, ty, filled, th, th / 2, COBALT_SOFT);
        int k = Math.max(10, h - 4);
        int kx = x + filled - k / 2;
        if (hover) RoundRect.glow(c, kx, y + (h - k) / 2, k, k, k / 2, COBALT, 0.6f, 4);
        RoundRect.fill(c, kx, y + (h - k) / 2, k, k, k / 2, 0xFFFFFFFF);
        RoundRect.ring(c, kx, y + (h - k) / 2, k, k, k / 2, COBALT);
    }

    /** A button; primary ones are cobalt with white text, secondary ones dark glass. */
    public static void button(GuiCanvas c, int x, int y, int w, int h, String label, boolean primary, boolean hover, boolean enabled, int size) {
        int r = Math.min(h / 2, Math.max(6, h / 4));
        if (primary) {
            if (hover && enabled) RoundRect.glow(c, x, y, w, h, r, COBALT, 0.7f, 5);
            RoundRect.fill(c, x, y, w, h, r, enabled ? (hover ? 0xFF5580FF : 0xFF4672FF) : 0x803D6BFF);
            c.fill(x + r, y + 1, x + w - r, y + 2, 0x30FFFFFF);
        } else {
            RoundRect.fill(c, x, y, w, h, r, hover && enabled ? 0xF0142046 : DARK);
            RoundRect.ring(c, x, y, w, h, r, hover && enabled ? BORDER_STRONG : BORDER);
        }
        int tw = c.uiWidth(label, size, true);
        c.uiText(label, x + (w - tw) / 2, y + (h - size) / 2, size, true, enabled ? TEXT : FAINT);
    }

    /** A filter chip; returns its width. */
    public static int chip(GuiCanvas c, int x, int y, int h, String label, boolean active, boolean hover, int size) {
        int pad = Math.max(10, h / 2);
        int w = c.uiWidth(label, size, active) + pad * 2;
        if (active) {
            RoundRect.fill(c, x, y, w, h, h / 3, COBALT);
        } else if (hover) {
            RoundRect.fill(c, x, y, w, h, h / 3, 0x40A9C1FF);
        }
        c.uiText(label, x + pad, y + (h - size) / 2, size, active, active ? 0xFFFFFFFF : MUTED);
        return w;
    }

    /** A small rounded tag (e.g. "HUD", "Pendiente"). Returns its width. */
    public static int tag(GuiCanvas c, int x, int y, String label, int size, int color) {
        int padX = Math.max(5, size / 2), h = size + Math.max(4, size / 2);
        int w = c.uiWidth(label, size, true) + padX * 2;
        RoundRect.fill(c, x, y, w, h, h / 2, withAlpha(color, 0x2E));
        c.uiText(label, x + padX, y + (h - size) / 2, size, true, color);
        return w;
    }

    /** A magnifying-glass icon of the given size. */
    public static void searchIcon(GuiCanvas c, int x, int y, int size, int color) {
        int d = Math.round(size * 0.72f);
        RoundRect.ring(c, x, y, d, d, d / 2, color);
        RoundRect.ring(c, x + 1, y + 1, d - 2, d - 2, (d - 2) / 2, withAlpha(color, 0x80));
        int h0 = x + d - 2, v0 = y + d - 2;
        for (int i = 0; i < size - d + 1; i++) c.fill(h0 + i, v0 + i, h0 + i + 2, v0 + i + 2, color);
    }

    /** A filled circle. */
    public static void dot(GuiCanvas c, int cx, int cy, int r, int color) {
        RoundRect.fill(c, cx - r, cy - r, r * 2, r * 2, r, color);
    }

    /** Results of ellipsize/wrap for recent arguments (both are pure for a given font). */
    private static final java.util.Map<String, Object> LAYOUT = new java.util.LinkedHashMap<>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Object> e) { return size() > 2048; }
    };

    /** Cuts the text with "…" so it fits in {@code maxW}. */
    public static String ellipsize(GuiCanvas c, String text, int maxW, int size, boolean bold) {
        if (c.uiWidth(text, size, bold) <= maxW) return text;
        String key = "e" + maxW + "|" + size + (bold ? "b|" : "r|") + text;
        Object hit = LAYOUT.get(key);
        if (hit instanceof String s) return s;
        String out = ellipsizeSlow(c, text, maxW, size, bold);
        LAYOUT.put(key, out);
        return out;
    }

    private static String ellipsizeSlow(GuiCanvas c, String text, int maxW, int size, boolean bold) {
        String dots = "…";
        int lo = 0, hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (c.uiWidth(text.substring(0, mid).trim() + dots, size, bold) <= maxW) lo = mid;
            else hi = mid - 1;
        }
        return lo == 0 ? dots : text.substring(0, lo).trim() + dots;
    }

    /** Word-wraps text to {@code maxW}; at most {@code maxLines} lines (the last one ellipsised). */
    @SuppressWarnings("unchecked")
    public static List<String> wrap(GuiCanvas c, String text, int maxW, int size, boolean bold, int maxLines) {
        String key = "w" + maxW + "|" + size + "|" + maxLines + (bold ? "b|" : "r|") + text;
        Object hit = LAYOUT.get(key);
        if (hit instanceof List<?> l) return (List<String>) l;
        List<String> out = java.util.Collections.unmodifiableList(wrapSlow(c, text, maxW, size, bold, maxLines));
        LAYOUT.put(key, out);
        return out;
    }

    private static List<String> wrapSlow(GuiCanvas c, String text, int maxW, int size, boolean bold, int maxLines) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String cand = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && c.uiWidth(cand, size, bold) > maxW) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(cand);
            }
        }
        if (!line.isEmpty()) out.add(line.toString());
        if (out.size() > maxLines) {
            List<String> cut = new ArrayList<>(out.subList(0, maxLines));
            cut.set(maxLines - 1, ellipsize(c, cut.get(maxLines - 1) + " " + out.get(maxLines), maxW, size, bold));
            return cut;
        }
        for (int i = 0; i < out.size(); i++) out.set(i, ellipsize(c, out.get(i), maxW, size, bold));
        return out;
    }

    public static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0xFFFFFF);
    }

    public static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
    }
}

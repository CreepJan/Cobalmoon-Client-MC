/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.Branding;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Cobalmoon Client badge: a small cobalt glass capsule with a crescent moon and the name, centred at the top of
 * the screen while playing. It is part of the client, so it cannot be turned off, hidden or moved; only its size and
 * colours change (saved per profile). A soft glow travels around its edge or breathes slowly (a still glow with
 * "reduce animations").
 *
 * <p>It never covers what matters: HUD elements that would overlap it are drawn just below it, and the boss bars and
 * the player list (Tab) start below it. The crosshair is in the middle of the screen, far from it.
 */
public final class BrandHud extends Module {
    public static final String TEXT = Branding.NAME;
    /** Capsule height and gap from the top of the screen, in GUI pixels at size 1. */
    public static final int HEIGHT = 15, MARGIN = 3;
    public static final double MIN_SIZE = 0.75, MAX_SIZE = 1.35;
    /** Seconds for the glow to travel once around the edge, and for one slow breath. */
    static final double SWEEP_SECONDS = 7.0, PULSE_SECONDS = 4.8;
    /** The capsule's glass colour (top, bottom): dark enough that the text reads on snow and in caves alike. */
    static final int GLASS_TOP = 0xD6223C86, GLASS_BOTTOM = 0xD8122456;
    private static final long T0 = System.nanoTime();

    public enum Glow { SWEEP, PULSE }

    private static BrandHud instance;

    final NumberSetting size = setting(new NumberSetting("size", "cobalmoon.brand.size", 1, MIN_SIZE, MAX_SIZE, 0.05));
    final ColorSetting textColor = setting(new ColorSetting("text_color", "cobalmoon.brand.text_color", 0xFFAFC6FF));
    final ColorSetting glowColor = setting(new ColorSetting("glow_color", "cobalmoon.brand.glow_color", 0xFF4F7DFF));
    final EnumSetting<Glow> glow = setting(new EnumSetting<>("glow", "cobalmoon.brand.glow", Glow.SWEEP,
            g -> "cobalmoon.brand.glow." + g.name().toLowerCase(Locale.ROOT)));

    private final Badge badge;

    public BrandHud() {
        super("brand_hud", "cobalmoon.module.brand_hud", "cobalmoon.module.brand_hud.desc", Category.HUD);
        instance = this;
        badge = hud(new Badge());
    }

    public static BrandHud module() { return instance; }

    /** Part of the client: always on, whatever a profile, an import or a button says. */
    @Override public boolean alwaysOn() { return true; }

    @Override public boolean enabledByDefault() { return true; }

    public List<Setting<?>> appearance() { return List.of(size, textColor, glowColor, glow); }

    public HudElement badge() { return badge; }

    // ---- where it is ----------------------------------------------------------------------------------------

    /** Size within the limits, so the badge never takes much room. */
    float scale() {
        double s = size.get();
        return (float) (Double.isNaN(s) ? 1 : Math.max(MIN_SIZE, Math.min(MAX_SIZE, s)));
    }

    /** Bottom edge of the badge on screen (GUI pixels): what the boss bars and the player list start below. */
    public static int bottom() {
        BrandHud m = instance;
        return m == null ? 0 : MARGIN + Math.round(HEIGHT * m.scale());
    }

    /** The badge's rectangle on screen (GUI pixels): x, y, w, h; null if there is no badge. */
    public static int[] area(HudCanvas c) {
        BrandHud m = instance;
        if (m == null) return null;
        float s = m.scale();
        int w = Math.max(1, Math.round(m.badge.width(c, false) * s)), h = Math.max(1, Math.round(HEIGHT * s));
        return new int[]{(c.screenWidth() - w) / 2, MARGIN, w, h};
    }

    /** Where an element drawn at {@code y} (size w × h) goes so it does not cover the badge. Tested. */
    public static int clearOf(int[] badge, int x, int y, int w, int h, int screenH) {
        if (badge == null) return y;
        boolean overlaps = x < badge[0] + badge[2] && x + w > badge[0] && y < badge[1] + badge[3] && y + h > badge[1];
        if (!overlaps) return y;
        return Math.max(0, Math.min(badge[1] + badge[3] + 2, screenH - h));
    }

    // ---- colours --------------------------------------------------------------------------------------------

    /** WCAG relative luminance of an RGB colour. */
    static double luminance(int rgb) {
        double r = lin((rgb >> 16) & 0xFF), g = lin((rgb >> 8) & 0xFF), b = lin(rgb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double lin(int c) {
        double v = c / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /**
     * The text colour actually drawn: the chosen one, lightened towards white just enough to keep at least 4.5:1
     * against the glass (so a dark choice can never make the name unreadable). Always opaque. Tested.
     */
    static int readable(int argb) {
        int glass = GLASS_TOP & 0xFFFFFF;
        int rgb = argb & 0xFFFFFF;
        for (int i = 0; i <= 20 && contrast(rgb, glass) < 4.5; i++) rgb = mix(argb & 0xFFFFFF, 0xFFFFFF, i / 20f);
        return 0xFF000000 | rgb;
    }

    private static int mix(int a, int b, float t) {
        int out = 0;
        for (int sh = 0; sh <= 16; sh += 8) {
            int ca = (a >> sh) & 0xFF, cb = (b >> sh) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << sh;
        }
        return out;
    }

    // ---- animation ------------------------------------------------------------------------------------------

    /** Where the glow is, 0..1 of its cycle: from one steady clock, so it never jumps between frames. Tested. */
    static double phase(long nanos, double periodSeconds) {
        double t = (nanos - T0) / 1e9 / periodSeconds;
        return t - Math.floor(t);
    }

    /** A slow, smooth breath (0..1, no sudden change). */
    static float breath(double phase) {
        return (float) (0.5 - 0.5 * Math.cos(phase * Math.PI * 2));
    }

    /**
     * The point at distance {@code s} along the edge of a w × h capsule (round ends of radius h/2), clockwise from
     * the left end of the top edge. Tested.
     */
    static float[] edgePoint(float w, float h, float s) {
        float r = h / 2f, straight = Math.max(0f, w - 2 * r), arc = (float) Math.PI * r;
        float p = 2 * straight + 2 * arc;
        s = ((s % p) + p) % p;
        if (s < straight) return new float[]{r + s, 0};
        s -= straight;
        if (s < arc) {
            double a = -Math.PI / 2 + s / r;
            return new float[]{(float) (w - r + r * Math.cos(a)), (float) (r + r * Math.sin(a))};
        }
        s -= arc;
        if (s < straight) return new float[]{w - r - s, h};
        s -= straight;
        double a = Math.PI / 2 + s / r;
        return new float[]{(float) (r + r * Math.cos(a)), (float) (r + r * Math.sin(a))};
    }

    static float perimeter(float w, float h) {
        float r = h / 2f;
        return 2 * Math.max(0f, w - 2 * r) + 2 * (float) Math.PI * r;
    }

    // ---- the moon -------------------------------------------------------------------------------------------

    /**
     * The crescent as horizontal runs, one list per pixel row of an {@code s} × {@code s} box: {x0, x1} pairs in
     * pixels (fractional ends are drawn with partial alpha, so the edge is smooth at any size). Tested.
     */
    static List<float[]> crescent(int s) {
        List<float[]> rows = new ArrayList<>();
        float r = s / 2f, cx = r, cy = r;
        float cr = r * 0.82f, ccx = cx + r * 0.46f, ccy = cy - r * 0.30f;
        for (int j = 0; j < s; j++) {
            float y = j + 0.5f;
            float dy = y - cy;
            if (Math.abs(dy) >= r) {
                rows.add(new float[0]);
                continue;
            }
            float half = (float) Math.sqrt(r * r - dy * dy);
            float a0 = cx - half, a1 = cx + half;
            float cdy = y - ccy;
            if (Math.abs(cdy) >= cr) {
                rows.add(new float[]{a0, a1});
                continue;
            }
            float ch = (float) Math.sqrt(cr * cr - cdy * cdy);
            float b0 = ccx - ch, b1 = ccx + ch;
            List<Float> runs = new ArrayList<>();
            if (b0 > a0) { runs.add(a0); runs.add(Math.min(a1, b0)); }
            if (b1 < a1) { runs.add(Math.max(a0, b1)); runs.add(a1); }
            float[] out = new float[runs.size()];
            for (int i = 0; i < out.length; i++) out[i] = runs.get(i);
            rows.add(out);
        }
        return rows;
    }

    private static void moon(GuiCanvas c, int x, int y, int s, int argb) {
        List<float[]> rows = crescent(s);
        int a = argb >>> 24, rgb = argb & 0xFFFFFF;
        for (int j = 0; j < rows.size(); j++) {
            float[] runs = rows.get(j);
            for (int i = 0; i + 1 < runs.length; i += 2) {
                float x0 = runs[i], x1 = runs[i + 1];
                if (x1 - x0 < 0.05f) continue;
                int f0 = (int) Math.ceil(x0), f1 = (int) Math.floor(x1);
                if (f1 > f0) c.fill(x + f0, y + j, x + f1, y + j + 1, argb);
                if (f0 > x0) edge(c, x + f0 - 1, y + j, a, rgb, f0 - x0);
                if (x1 > f1 && f1 >= f0) edge(c, x + f1, y + j, a, rgb, x1 - f1);
            }
        }
    }

    private static void edge(GuiCanvas c, int x, int y, int a, int rgb, float cover) {
        int ea = Math.round(a * Math.min(1f, cover));
        if (ea > 8) c.fill(x, y, x + 1, y + 1, (ea << 24) | rgb);
    }

    // ---- drawing ----------------------------------------------------------------------------------------------

    private static int textPx(float k) { return Math.max(9, Math.round(8.6f * k)); }

    private final class Badge extends HudElement {
        Badge() {
            super("brand_hud", "cobalmoon.module.brand_hud", new HudLayout(Anchor.TOP_CENTER, 0, MARGIN));
        }

        /** Fixed in place: centred at the top, the chosen size, fully visible. Saved or imported layouts can't move it. */
        private void pin() {
            HudLayout l = layout();
            l.anchor = Anchor.TOP_CENTER;
            l.offsetX = 0;
            l.offsetY = MARGIN;
            l.scale = scale();
            l.opacity = 1f;
            l.background = false;
            l.rgb = false;
        }

        @Override public boolean locked() { return true; }

        @Override public boolean supportsBackground() { return false; }

        private static float guiScale() {
            try {
                return (float) Minecraft.getInstance().getWindow().getGuiScale();
            } catch (Throwable t) {
                return 1f; // no window (unit tests)
            }
        }

        @Override
        public int width(HudCanvas c, boolean preview) {
            pin();
            // in units: padding, moon, gap, name, padding; the name measured at the size it is drawn in the game
            float k = Math.max(1f, guiScale() * scale());
            int textW;
            if (c instanceof GuiCanvas g) textW = Math.round(g.uiWidth(TEXT, textPx(k), true) / k);
            else textW = c.textWidth(TEXT);
            return 6 + 9 + 4 + textW + 8;
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            pin();
            return HEIGHT;
        }

        @Override
        public void render(HudCanvas hc, boolean preview) {
            if (!(hc instanceof GuiCanvas c)) return;
            int units = width(c, preview);
            // real screen pixels per unit here (GUI scale × the element's size, or the menu preview's own scale),
            // so the glass, moon and name are drawn crisp, pixel for pixel
            float k = Math.max(1f, guiScale() * c.poseScale());
            c.push(0, 0, 1f / k);
            try {
                draw(c, Math.round(units * k), Math.round(HEIGHT * k), k);
            } finally {
                c.pop();
            }
        }

        private void draw(GuiCanvas c, int w, int h, float k) {
            int r = h / 2;
            int glowRgb = glowColor.get() & 0xFFFFFF;
            boolean still = CobalmoonClient.reduceMotion();
            long now = System.nanoTime();
            boolean sweep = glow.get() == Glow.SWEEP;
            float b = still ? 0.5f : breath(phase(now, PULSE_SECONDS));

            // soft halo: breathing slowly in "pulse", nearly still under the travelling light in "sweep"
            float halo = sweep ? 0.55f + 0.1f * b : 0.35f + 0.5f * b;
            RoundRect.glow(c, 0, 0, w, h, r, 0xFF000000 | glowRgb, halo, Math.max(2, Math.round(3 * k)));
            // glass body, a faint top highlight, and the edge
            RoundRect.gradient(c, 0, 0, w, h, r, GLASS_TOP, GLASS_BOTTOM);
            c.fill(r, Math.max(1, Math.round(k * 0.6f)), w - r, Math.max(1, Math.round(k * 0.6f)) + 1, 0x30FFFFFF);
            int edgeA = sweep ? 0xA8 : 0x80 + Math.round(0x60 * b);
            RoundRect.ring(c, 0, 0, w, h, r, (edgeA << 24) | glowRgb);
            if (sweep && !still) sweepLight(c, w, h, k, glowRgb, phase(now, SWEEP_SECONDS));

            // the moon and the name
            int text = readable(textColor.get());
            int ms = Math.round(9 * k), mx = Math.round(6 * k), my = (h - ms) / 2;
            moon(c, mx + Math.max(1, Math.round(k * 0.5f)), my + Math.max(1, Math.round(k * 0.5f)), ms, 0x90050A1C);
            moon(c, mx, my, ms, text);
            int px = textPx(k);
            int tx = mx + ms + Math.round(4 * k), ty = (h - px) / 2;
            int sh = Math.max(1, Math.round(k * 0.5f));
            c.uiText(TEXT, tx + sh, ty + sh, px, true, 0xA0050A1C);
            c.uiText(TEXT, tx, ty, px, true, text);
        }

        /** A short bright stretch of the edge, fading at both ends, moving round the capsule. */
        private void sweepLight(GuiCanvas c, int w, int h, float k, int rgb, double phase) {
            float p = perimeter(w, h);
            float len = p * 0.22f, head = (float) (phase * p);
            // one-pixel steps along the edge's centre line, so the light is a continuous stroke on the border
            int dot = Math.max(1, Math.round(k * 0.6f)), spread = Math.max(1, Math.round(k * 0.7f));
            float inset = dot / 2f;
            for (float d = -len / 2; d <= len / 2; d += 1f) {
                float t = 1f - (2 * d / len) * (2 * d / len); // 1 in the middle, 0 at the ends
                float a = t * t;
                float[] pt = edgePoint(w - 2 * inset, h - 2 * inset, head + d);
                int x = Math.round(pt[0] + inset - dot / 2f), y = Math.round(pt[1] + inset - dot / 2f);
                int ab = Math.round(0x16 * a);
                if (ab > 1) c.fill(x - spread, y - spread, x + dot + spread, y + dot + spread, (ab << 24) | rgb);
                int ad = Math.round(0xF0 * a);
                if (ad > 4) c.fill(x, y, x + dot, y + dot, (ad << 24) | mix(rgb, 0xFFFFFF, 0.45f * a));
            }
        }
    }
}

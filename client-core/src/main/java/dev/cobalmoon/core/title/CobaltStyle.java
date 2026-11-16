/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.title;

import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.render.GuiCanvas;

/**
 * Cobalmoon's menu look, shared by the title screen and (through per-version mixins) every vanilla button,
 * slider and menu background: rounded dark buttons with a cobalt glow, and the outer-space backdrop.
 */
public final class CobaltStyle {
    static final int COBALT = 0xFF2F6BFF;
    static final int COBALT_SOFT = 0xFF5B8CFF;
    static final int BORDER = 0xFF2A3A66;
    static final int BORDER_OFF = 0xFF2A3350;
    static final int FILL = 0xF00A1222;
    static final int FILL_HOVER = 0xF0122046;
    static final int FILL_OFF = 0xC00A1222;

    private CobaltStyle() {}

    /** Button background. {@code hover} is the eased hover amount (0..1); alpha fades the whole button. */
    public static void button(GuiCanvas c, int x, int y, int w, int h, boolean primary, boolean enabled, float hover, float alpha) {
        float old = c.setAlpha(alpha);
        int r = Math.max(2, Math.min(h / 2 - 2, w / 2));
        if (enabled) {
            float glow = (primary ? 0.65f : 0.18f) + hover * 0.55f;
            RoundRect.glow(c, x, y, w, h, r, primary || hover > 0.05f ? COBALT : COBALT_SOFT, glow);
        }
        int border = !enabled ? BORDER_OFF : primary ? COBALT_SOFT : lerp(BORDER, COBALT_SOFT, hover);
        RoundRect.fill(c, x, y, w, h, r, border);
        RoundRect.fill(c, x + 1, y + 1, w - 2, h - 2, r - 1, enabled ? lerp(FILL, FILL_HOVER, hover) : FILL_OFF);
        c.setAlpha(old);
    }

    /** Slider track: the part left of the handle is filled with cobalt. */
    public static void sliderTrack(GuiCanvas c, int x, int y, int w, int h, double value, boolean enabled, float hover, float alpha) {
        float old = c.setAlpha(alpha);
        int r = Math.max(2, h / 2 - 2);
        if (enabled && hover > 0.01f) RoundRect.glow(c, x, y, w, h, r, COBALT_SOFT, hover * 0.5f);
        RoundRect.fill(c, x, y, w, h, r, enabled ? lerp(BORDER, COBALT_SOFT, hover) : BORDER_OFF);
        RoundRect.fill(c, x + 1, y + 1, w - 2, h - 2, r - 1, enabled ? FILL : FILL_OFF);
        int filled = (int) Math.round((w - 2) * Math.max(0, Math.min(1, value)));
        if (enabled && filled > 2) RoundRect.fill(c, x + 1, y + 1, filled, h - 2, r - 1, 0x803D7BFF);
        c.setAlpha(old);
    }

    /** Slider handle: a small glowing pill. */
    public static void sliderHandle(GuiCanvas c, int x, int y, int w, int h, boolean enabled, float hover, float alpha) {
        float old = c.setAlpha(alpha);
        int r = Math.max(2, w / 2);
        if (enabled) RoundRect.glow(c, x, y, w, h, r, COBALT, 0.45f + hover * 0.5f);
        RoundRect.fill(c, x, y, w, h, r, enabled ? lerp(COBALT_SOFT, 0xFFDCE6FF, hover) : BORDER_OFF);
        c.setAlpha(old);
    }

    /** Backdrop for menus outside a world: space plus a slight darkening so lists and text stay readable. */
    public static void menuBackdrop(GuiCanvas c, int w, int h, int mx, int my) {
        Space.render(c, w, h, mx, my);
        c.fill(0, 0, w, h, 0x400A1222);
    }

    /** A fresh animation state for one vanilla widget (see {@link #animate}). */
    public static long[] newState() {
        return new long[4];
    }

    /**
     * Eases a vanilla widget's hover glow and plays the hover sound when the mouse enters it. State:
     * {hover amount (float bits), last frame nanos, initialised (0/1), mouse over last frame (0/1)}.
     * {@code hovered} includes keyboard focus; the sound only reacts to the mouse.
     */
    public static float animate(long[] state, boolean hovered, boolean mouseOver, boolean enabled) {
        long now = System.nanoTime();
        float dt = state[1] == 0 ? 0f : Math.min(0.1f, (now - state[1]) / 1e9f);
        state[1] = now;
        float hover = Float.intBitsToFloat((int) state[0]);
        hover += ((hovered ? 1f : 0f) - hover) * (1f - (float) Math.exp(-dt * 14f));
        state[0] = Float.floatToRawIntBits(hover);
        boolean was = state[3] != 0;
        // First frame of a widget: remember the state silently, so a button that appears under the cursor
        // (e.g. "Done" right after clicking another button) does not make a sound.
        if (state[2] != 0 && mouseOver && !was && enabled && TitleScreenModule.hoverSound()) HoverSound.play();
        state[2] = 1;
        state[3] = mouseOver ? 1 : 0;
        return hover;
    }

    static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import dev.cobalmoon.api.hud.HudCanvas;

/**
 * {@link HudCanvas} plus the transforms the core needs. Each Minecraft version provides one
 * implementation wrapping its own GUI drawing class.
 */
public interface GuiCanvas extends HudCanvas {
    /** Moves the origin to (x, y) and scales; must be balanced with {@link #pop()}. */
    void push(float x, float y, float scale);

    void pop();

    /** Multiplies the alpha of everything drawn after this call (0..1). Returns the previous value. */
    float setAlpha(float alpha);

    float alpha();

    /** Clips drawing to the rectangle, in screen coordinates. Must be balanced with {@link #endClip()}. */
    void clip(int x1, int y1, int x2, int y2);

    void endClip();

    /**
     * Starts a new drawing layer: everything drawn afterwards appears above everything drawn before.
     * Needed because Minecraft batches all text after all fills within one layer.
     */
    void nextLayer();

    /** Draws an item icon (16×16) at (x, y), like the hotbar does. */
    void item(net.minecraft.world.item.ItemStack stack, int x, int y);

    /** An item icon with its count (or {@code countText} when given) and durability bar, as inventory slots show it. */
    default void itemWithCount(net.minecraft.world.item.ItemStack stack, int x, int y, String countText) { item(stack, x, y); }

    /**
     * Draws a whole Cobalmoon texture ({@code assets/cobalmoon/<path>}, {@code texW×texH} pixels) scaled into
     * the rectangle (x, y, w, h), tinted by {@code argb} (white = unchanged; its alpha fades the image).
     */
    void image(String path, int x, int y, int w, int h, int texW, int texH, int argb);

    /** Vertical gradient from {@code top} to {@code bottom}; falls back to one fill per row. */
    default void gradient(int x1, int y1, int x2, int y2, int top, int bottom) {
        int h = y2 - y1;
        for (int i = 0; i < h; i++) {
            float t = h == 1 ? 0f : i / (float) (h - 1);
            int c = 0;
            for (int sh = 0; sh <= 24; sh += 8) {
                int a = (top >>> sh) & 0xFF, b = (bottom >>> sh) & 0xFF;
                c |= Math.round(a + (b - a) * t) << sh;
            }
            fill(x1, y1 + i, x2, y1 + i + 1, c);
        }
    }

    /**
     * Draws a player's head (face and hat layer) from the skin the client already has cached for that player, as
     * the tab list does. Returns false, drawing nothing, when the client has no skin for them.
     */
    default boolean playerHead(java.util.UUID id, int x, int y, int size) { return false; }

    /** Scale of the current transform (1 = no push applied), to draw at whole physical pixels. */
    default float poseScale() { return 1f; }

    /** Like {@link #push}, then turns by {@code radians} (clockwise on screen) around (x, y). */
    default void pushRotated(float x, float y, float scale, float radians) { push(x, y, scale); }

    /** Whether {@link #imageRegion} draws (false for canvases without a GPU, e.g. in unit tests). */
    default boolean canDrawTextures() { return false; }

    /**
     * Draws the {@code rw×rh} region at (u, v) of a Cobalmoon texture ({@code texW×texH}) into (x, y, w, h),
     * tinted by {@code argb}. Does nothing unless {@link #canDrawTextures()}.
     */
    default void imageRegion(String path, int x, int y, int w, int h, int u, int v, int rw, int rh, int texW, int texH, int argb) {}

    /**
     * Draws text in Cobalmoon's interface font (Inter) at {@code size} pixels of the current coordinate space —
     * meant for the menu, which draws in real pixels (see {@link dev.cobalmoon.core.ui.UiFont}).
     */
    void uiText(String text, int x, int y, int size, boolean bold, int argb);

    // ---- styled text: the HUD appearance's font, size and shadow -------------------------------------------------

    @Override
    default dev.cobalmoon.api.hud.HudStyle style() { return HudStyles.current(); }

    /** Real pixels per GUI unit for styled text: the element's (set by the renderer), else the current pose's. */
    private float textPixels() {
        float k = HudStyles.unitPixels();
        return k > 0 ? k : Panels.pixels(this);
    }

    /** Inter's pixel size for the style at {@code k} pixels per unit (Minecraft's line is 9 units). */
    private int interPx(dev.cobalmoon.api.hud.HudStyle s, float k) {
        return dev.cobalmoon.core.ui.UiFont.snap(9f * s.textScale() * k);
    }

    @Override
    default int lineHeight() {
        var s = style();
        if (s.font() == dev.cobalmoon.api.hud.HudStyle.Font.MINECRAFT) return Math.max(1, Math.round(fontHeight() * s.textScale()));
        float k = textPixels();
        return Math.max(1, (int) Math.ceil(interPx(s, k) / k));
    }

    @Override
    default int styledWidth(String text) {
        var s = style();
        if (s.font() == dev.cobalmoon.api.hud.HudStyle.Font.MINECRAFT) return (int) Math.ceil(textWidth(text) * s.textScale());
        float k = textPixels();
        return (int) Math.ceil(uiWidth(text, interPx(s, k), s.font() == dev.cobalmoon.api.hud.HudStyle.Font.INTER_BOLD) / k);
    }

    @Override
    default void styledText(String text, int x, int y, int argb, boolean shadow) {
        var s = style();
        boolean shade = shadow && s.textShadow();
        if (s.font() == dev.cobalmoon.api.hud.HudStyle.Font.MINECRAFT) {
            if (s.textScale() == 1f) {
                text(text, x, y, argb, shade);
                return;
            }
            push(x, y, s.textScale());
            try {
                text(text, 0, 0, argb, shade);
            } finally {
                pop();
            }
            return;
        }
        float k = textPixels();
        int px = interPx(s, k);
        boolean bold = s.font() == dev.cobalmoon.api.hud.HudStyle.Font.INTER_BOLD;
        push(x, y, 1f / k); // real pixels: Inter stays crisp at every GUI scale
        try {
            if (shade) {
                int o = Math.max(1, Math.round(px / 14f));
                uiText(text, o, o, px, bold, (((argb >>> 24) * 0x90 / 0xFF) << 24) | 0x05080F);
            }
            uiText(text, 0, 0, px, bold, argb);
        } finally {
            pop();
        }
    }

    /** Minecraft text with its own style (font, colour) at GUI scale; the style's colour wins over {@code argb}'s. */
    default void component(net.minecraft.network.chat.Component text, int x, int y, int argb) {}

    /** Width of {@link #uiText} text. */
    int uiWidth(String text, int size, boolean bold);

    /** Applies the current alpha multiplier to an ARGB colour. */
    static int mulAlpha(int argb, float alpha) {
        if (alpha >= 1f) return argb;
        int a = Math.round((argb >>> 24) * Math.max(0f, alpha));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}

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

    /**
     * Draws a whole Cobalmoon texture ({@code assets/cobalmoon/<path>}, {@code texW×texH} pixels) scaled into
     * the rectangle (x, y, w, h), tinted by {@code argb} (white = unchanged; its alpha fades the image).
     */
    void image(String path, int x, int y, int w, int h, int texW, int texH, int argb);

    /**
     * Draws text in Cobalmoon's interface font (Inter) at {@code size} pixels of the current coordinate space —
     * meant for the menu, which draws in real pixels (see {@link dev.cobalmoon.core.ui.UiFont}).
     */
    void uiText(String text, int x, int y, int size, boolean bold, int argb);

    /** Width of {@link #uiText} text. */
    int uiWidth(String text, int size, boolean bold);

    /** Applies the current alpha multiplier to an ARGB colour. */
    static int mulAlpha(int argb, float alpha) {
        if (alpha >= 1f) return argb;
        int a = Math.round((argb >>> 24) * Math.max(0f, alpha));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}

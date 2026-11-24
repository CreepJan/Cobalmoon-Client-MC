/*
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */
package dev.cobalmoon.api.hud;

/**
 * How HUD panels and their text look: the shared "HUD Appearance" of the client, or an element's own when it
 * overrides it. The renderer draws the panel; elements read the text values (font, size, padding, line spacing,
 * icon size) through {@link HudCanvas#style()} and its styled-text helpers, so a text element follows the
 * appearance without knowing about it.
 */
public record HudStyle(Base base, float radius, int background, int border, float borderWidth, float shadow,
                       float shadowBlur, int text, int accent, Font font, float textScale, boolean textShadow,
                       int padding, int lineSpacing, int iconSize, boolean animate) {
    /** How panels are drawn. */
    public enum Base {
        /** Dark translucent glass, a faint top light, a thin cobalt edge and a soft shadow. */
        COBALT_GLASS,
        /** A plain rounded panel with a soft shadow. */
        SOFT_ROUNDED,
        /** No panel: only the text, with a shadow so it reads on any scene. */
        MINIMAL,
        /** Minecraft's look: square, flat, no edge or shadow. */
        VANILLA
    }

    /** The text font: Minecraft's own, or Cobalmoon's Inter (regular or bold). */
    public enum Font { MINECRAFT, INTER, INTER_BOLD }

    /** The look HUD elements had before the shared appearance (used where no appearance is set, e.g. tests). */
    public static final HudStyle CLASSIC = new HudStyle(Base.VANILLA, 0, 0x99101828, 0, 0, 0, 0,
            0xFFE9EDF2, 0xFF3D6BFF, Font.MINECRAFT, 1f, true, 4, 2, 16, false);

    /** Whether a panel is drawn behind the element. */
    public boolean panel() { return base != Base.MINIMAL; }

    /** The corner radius actually used (square for the vanilla look). */
    public float cornerRadius() { return base == Base.VANILLA ? 0 : radius; }
}

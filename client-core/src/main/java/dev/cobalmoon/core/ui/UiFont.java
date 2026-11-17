/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.ui;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * Cobalmoon's interface font: Inter (SIL OFL 1.1, {@code assets/cobalmoon/font/INTER-LICENSE.txt}).
 *
 * <p>Minecraft rasterises a TrueType font once, at the size its definition declares. To get crisp text the menu
 * draws in real pixels and picks the definition whose size is closest to the size it wants
 * ({@code font/ui_regular_<px>.json}, {@code font/ui_bold_<px>.json}), so glyphs are shown at 1:1.
 */
public final class UiFont {
    /** Pixel sizes that have a font definition (must match the files in assets/cobalmoon/font). */
    public static final int[] SIZES = {10, 11, 12, 13, 14, 15, 16, 18, 20, 22, 25, 28, 32, 36, 42};
    private static final Map<String, Style> STYLES = new HashMap<>();

    private UiFont() {}

    /** The available size closest to {@code px}. */
    public static int snap(float px) {
        int best = SIZES[0];
        for (int s : SIZES) if (Math.abs(s - px) < Math.abs(best - px)) best = s;
        return best;
    }

    public static Style style(int size, boolean bold) {
        String key = (bold ? "ui_bold_" : "ui_regular_") + snap(size);
        return STYLES.computeIfAbsent(key, k -> Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("cobalmoon", k))));
    }

    /**
     * How far to move text down so it sits centred in a box of height {@code size} starting at the given y.
     *
     * <p>Minecraft puts every TrueType glyph on a baseline 7 px below the drawing position, whatever the font
     * size, so larger text drifts upwards. Inter's cap height is 0.73 em and its x-height 0.55 em; placing the
     * baseline at 0.83 of the box centres mixed-case text optically.
     */
    public static int baselineShift(int size) {
        return Math.round(snap(size) * 0.83f) - 7;
    }

    /** Widths measured recently: the menu asks for the same strings every frame. */
    private static final Map<String, Integer> WIDTHS = new java.util.LinkedHashMap<>(512, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Integer> e) { return size() > 4096; }
    };

    /** Width of {@code text} at {@code size}, measured once with {@code measure} and then remembered. */
    public static int cachedWidth(String text, int size, boolean bold, java.util.function.IntSupplier measure) {
        String key = (bold ? "b" : "r") + snap(size) + "|" + text;
        Integer w = WIDTHS.get(key);
        if (w == null) {
            w = measure.getAsInt();
            WIDTHS.put(key, w);
        }
        return w;
    }

    /** Forgets measured widths (after a resource reload the font may differ). */
    public static void clearCache() { WIDTHS.clear(); }

    public static Component text(String text, int size, boolean bold) {
        return Component.literal(text).withStyle(style(size, bold));
    }
}

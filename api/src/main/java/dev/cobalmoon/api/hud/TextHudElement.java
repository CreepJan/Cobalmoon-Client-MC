/*
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */
package dev.cobalmoon.api.hud;

import java.util.List;

/**
 * HUD element that shows one or more lines of text using the layout's colours. Lines may start
 * with a label separated by {@link #LABEL_SEPARATOR} (e.g. {@code "FPS\u0000144"}): the label is drawn
 * in the accent colour and the value in the text colour.
 */
public abstract class TextHudElement extends HudElement {
    public static final char LABEL_SEPARATOR = '\u0000';
    /** The classic padding and line spacing (the appearance's own are used when drawing). */
    public static final int PADDING = 4;
    public static final int LINE_SPACING = 2;

    protected TextHudElement(String id, String name, HudLayout defaults) {
        super(id, name, defaults);
    }

    protected TextHudElement(String id, String name, Anchor anchor, int offsetX, int offsetY) {
        this(id, name, new HudLayout(anchor, offsetX, offsetY));
    }

    /** Lines to draw. {@code preview} is true in the HUD editor. */
    protected abstract List<String> lines(boolean preview);

    /** Helper for a "label value" line. */
    protected static String labeled(String label, String value) {
        return label + LABEL_SEPARATOR + value;
    }

    private static String plain(String line) {
        return line.replace(String.valueOf(LABEL_SEPARATOR), " ");
    }

    @Override
    public int width(HudCanvas c, boolean preview) {
        int w = 0;
        for (String l : lines(preview)) w = Math.max(w, c.styledWidth(plain(l)));
        return w + c.style().padding() * 2;
    }

    @Override
    public int height(HudCanvas c, boolean preview) {
        int n = Math.max(1, lines(preview).size());
        HudStyle s = c.style();
        return n * c.lineHeight() + (n - 1) * s.lineSpacing() + s.padding() * 2;
    }

    /**
     * Draws the lines in the appearance's font, size and spacing (labels in the accent colour, values in the text
     * colour, both taken from the layout, which the renderer fills from the appearance).
     */
    @Override
    public void render(HudCanvas c, boolean preview) {
        HudLayout l = layout();
        HudStyle s = c.style();
        int pad = s.padding(), y = pad;
        boolean shadow = l.shadow;
        for (String line : lines(preview)) {
            int sep = line.indexOf(LABEL_SEPARATOR);
            if (sep >= 0) {
                String label = line.substring(0, sep) + " ";
                c.styledText(label, pad, y, l.accentColor, shadow);
                c.styledText(line.substring(sep + 1), pad + c.styledWidth(label), y, l.textColor, shadow);
            } else {
                c.styledText(line, pad, y, l.textColor, shadow);
            }
            y += c.lineHeight() + s.lineSpacing();
        }
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

/**
 * Smooth "RGB" colours: the hue turns continuously through the rainbow. Saturation is kept a little below
 * full so the colours stay readable and pleasant instead of neon.
 */
public final class Rainbow {
    private static final float SATURATION = 0.72f, VALUE = 1f;

    private Rainbow() {}

    /** Hue (0..1) at {@code nanos} for a turn every {@code seconds}, shifted by {@code offset} turns. */
    public static float hue(long nanos, float seconds, double offset) {
        double t = nanos / 1e9 / Math.max(0.25, seconds) + offset;
        return (float) (t - Math.floor(t));
    }

    /** The rainbow colour now, keeping the alpha of {@code argb}. */
    public static int at(int argb, float seconds, double offset) {
        return (argb & 0xFF000000) | rgb(hue(System.nanoTime(), seconds, offset), SATURATION, VALUE);
    }

    /** HSV (all 0..1) to packed RGB. Pure; tested. */
    public static int rgb(float h, float s, float v) {
        float hh = (h - (float) Math.floor(h)) * 6f;
        int sector = (int) hh;
        float f = hh - sector;
        float p = v * (1 - s), q = v * (1 - s * f), t = v * (1 - s * (1 - f));
        float r, g, b;
        switch (sector) {
            case 0 -> { r = v; g = t; b = p; }
            case 1 -> { r = q; g = v; b = p; }
            case 2 -> { r = p; g = v; b = t; }
            case 3 -> { r = p; g = q; b = v; }
            case 4 -> { r = t; g = p; b = v; }
            default -> { r = v; g = p; b = q; }
        }
        return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
    }
}

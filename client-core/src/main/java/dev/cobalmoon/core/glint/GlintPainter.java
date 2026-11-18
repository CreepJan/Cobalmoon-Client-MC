/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.glint;

import java.util.Random;

/**
 * Paints a glint texture in code: a tileable pattern per style, coloured and scaled by opacity and intensity.
 * The glint pipeline adds the texture onto the item, so black means "nothing" and brighter means stronger;
 * alpha stays opaque (the shader discards nearly transparent texels). Pure Java, so it is unit-tested.
 */
public final class GlintPainter {
    public enum Style { VANILLA, COBALT, NEBULA, AURORA, PRISM }

    public static final int SIZE = 128;

    /** What to paint. {@code vanilla} is the game's own glint (ARGB, any size), used by the Vanilla style. */
    public record Spec(Style style, boolean gradient, int color, int color2, float opacity, float intensity) {}

    private GlintPainter() {}

    /** The texture as ARGB pixels, {@code size}×{@code size} (or the vanilla image's size for Vanilla). */
    public static int[] paint(Spec s, int size, int[] vanilla, int vanillaW, int vanillaH) {
        if (s.style() == Style.VANILLA && vanilla != null && vanillaW > 0 && vanillaH > 0) {
            int[] out = new int[vanillaW * vanillaH];
            float k = s.opacity() * s.intensity();
            for (int i = 0; i < out.length; i++) {
                int p = vanilla[i];
                out[i] = rgb(((p >> 16) & 0xFF) / 255f * k, ((p >> 8) & 0xFF) / 255f * k, (p & 0xFF) / 255f * k);
            }
            return out;
        }
        int[] out = new int[size * size];
        Noise noise = s.style() == Style.NEBULA ? new Noise(8, 31) : null;
        Noise fine = s.style() == Style.NEBULA ? new Noise(16, 57) : null;
        float k = s.opacity() * s.intensity();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float u = x / (float) size, v = y / (float) size;
                float p = pattern(s.style(), u, v, noise, fine);
                float[] c = colour(s, u, v);
                out[y * size + x] = rgb(c[0] * p * k, c[1] * p * k, c[2] * p * k);
            }
        }
        return out;
    }

    /** Pattern strength 0..1 at (u, v); every style tiles seamlessly (whole-number frequencies only). */
    static float pattern(Style style, float u, float v, Noise noise, Noise fine) {
        double tau = Math.PI * 2;
        return switch (style) {
            case COBALT -> {
                // sharp diagonal streaks with a fainter crossing set: a polished-metal sheen
                double a = Math.pow(Math.max(0, Math.sin(tau * (u + v) * 2)), 8);
                double b = Math.pow(Math.max(0, Math.sin(tau * (u - v) * 3 + 1.3)), 14) * 0.45;
                yield (float) Math.min(1, a + b + 0.06);
            }
            case NEBULA -> {
                float n = noise.at(u, v) * 0.7f + fine.at(u, v) * 0.3f;
                float s = smooth(0.35f, 0.85f, n);
                yield 0.08f + 0.92f * s * s;
            }
            case AURORA -> {
                // soft waving curtains
                double wave = v + 0.12 * Math.sin(tau * u * 2) + 0.05 * Math.sin(tau * u * 5 + 0.7);
                double band = Math.pow(0.5 + 0.5 * Math.sin(tau * wave * 3), 3);
                yield (float) (0.05 + 0.95 * band);
            }
            case PRISM -> {
                double a = 0.5 + 0.5 * Math.sin(tau * (u + v) * 2);
                yield (float) (0.25 + 0.75 * a * a);
            }
            case VANILLA -> 0.5f; // only without the game's texture (unit tests)
        };
    }

    /** Colour (0..1 RGB) at (u, v): the colour, a two-colour gradient, or the rainbow for Prism. */
    static float[] colour(Spec s, float u, float v) {
        if (s.style() == Style.PRISM) {
            float hue = frac(u + v);
            return hsv(hue, 0.85f, 1f);
        }
        int c = s.color();
        if (s.gradient()) {
            // there and back along the diagonal, so it tiles
            float t = (float) (0.5 - 0.5 * Math.cos(Math.PI * 2 * frac(u + v)));
            c = lerp(s.color(), s.color2(), t);
        }
        return new float[]{((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f};
    }

    static int lerp(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (r << 16) | (g << 8) | bl;
    }

    static int rgb(float r, float g, float b) {
        return 0xFF000000 | (c255(r) << 16) | (c255(g) << 8) | c255(b);
    }

    private static int c255(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }

    private static float frac(float v) { return v - (float) Math.floor(v); }

    private static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** HSV (0..1 each) to RGB 0..1, for previews elsewhere. */
    public static float[] hsvPublic(float h, float s, float v) { return hsv(h, s, v); }

    static float[] hsv(float h, float s, float v) {
        float i = (float) Math.floor(h * 6), f = h * 6 - i;
        float p = v * (1 - s), q = v * (1 - f * s), t = v * (1 - (1 - f) * s);
        return switch (((int) i) % 6) {
            case 0 -> new float[]{v, t, p};
            case 1 -> new float[]{q, v, p};
            case 2 -> new float[]{p, v, t};
            case 3 -> new float[]{p, q, v};
            case 4 -> new float[]{t, p, v};
            default -> new float[]{v, p, q};
        };
    }

    /** Tileable value noise on a {@code cells}-wide grid, 0..1. */
    static final class Noise {
        private final float[] grid;
        private final int cells;

        Noise(int cells, long seed) {
            this.cells = cells;
            grid = new float[cells * cells];
            Random r = new Random(seed);
            for (int i = 0; i < grid.length; i++) grid[i] = r.nextFloat();
        }

        float at(float u, float v) {
            float x = frac(u) * cells, y = frac(v) * cells;
            int x0 = (int) x, y0 = (int) y, x1 = (x0 + 1) % cells, y1 = (y0 + 1) % cells;
            float fx = x - x0, fy = y - y0;
            fx = fx * fx * (3 - 2 * fx);
            fy = fy * fy * (3 - 2 * fy);
            float a = grid[y0 * cells + x0], b = grid[y0 * cells + x1], c = grid[y1 * cells + x0], d = grid[y1 * cells + x1];
            return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
        }
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import java.util.Random;

/**
 * The newer sky images of Custom Skies, painted in code as plain ARGB arrays (white with the strength in the alpha
 * channel, tinted when drawn), so they can be made off the render thread and tested without a game. The ones laid on
 * the sky dome wrap around horizontally (no seam as you turn) and fade out towards the horizon and the zenith, so the
 * horizon line stays clean and the top of the dome shows no pinch.
 */
public final class SkyArt {
    private SkyArt() {}

    static int argb(float a) {
        int v = Math.max(0, Math.min(255, Math.round(a * 255)));
        return (v << 24) | 0xFFFFFF;
    }

    static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** Value noise wrapping every {@code period} cells horizontally (and vertically), 0..1. */
    private static final class Noise {
        private final float[] g;
        private final int n;

        Noise(int n, long seed) {
            this.n = n;
            g = new float[n * n];
            Random r = new Random(seed);
            for (int i = 0; i < g.length; i++) g[i] = r.nextFloat();
        }

        float at(float x, float y) {
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
            float fx = x - x0, fy = y - y0;
            fx = fx * fx * (3 - 2 * fx);
            fy = fy * fy * (3 - 2 * fy);
            float a = v(x0, y0), b = v(x0 + 1, y0), c = v(x0, y0 + 1), d = v(x0 + 1, y0 + 1);
            float top = a + (b - a) * fx, bot = c + (d - c) * fx;
            return top + (bot - top) * fy;
        }

        private float v(int x, int y) { return g[Math.floorMod(y, n) * n + Math.floorMod(x, n)]; }
    }

    /** Fractal noise over u, v in 0..1 (wrapping), 0..1. */
    private static float fbm(Noise[] o, float u, float v) {
        float s = 0, amp = 0.5f, norm = 0;
        for (Noise n : o) {
            s += n.at(u * n.n, v * n.n) * amp;
            norm += amp;
            amp *= 0.5f;
        }
        return s / norm;
    }

    private static Noise[] octaves(long seed, int... cells) {
        Noise[] o = new Noise[cells.length];
        for (int i = 0; i < cells.length; i++) o[i] = new Noise(cells[i], seed * 977 + i);
        return o;
    }

    /**
     * How much of a dome texture shows at row {@code v} (0 at the zenith, 1 just below the horizon): nothing below
     * the horizon, a soft rise above it, and a gentle fade at the very top. Tested.
     */
    static float domeFade(float v) {
        return smooth(0.92f, 0.76f, v) * smooth(0.0f, 0.1f, v);
    }

    // ---- energy webs --------------------------------------------------------------------------------------------

    /**
     * Branched filaments: the borders between jittered cells, bent by noise (so they wander like discharges), with
     * finer branches from a second, smaller set of cells. {@code core} gives thin bright lines, otherwise the wide
     * glow around them. {@code w × h}, wrapping horizontally. Tested.
     */
    public static int[] web(int w, int h, long seed, boolean core) {
        int[] out = new int[w * h];
        float[] big = cellBorders(w, h, 8, 4, seed, 0.09f);
        float[] small = cellBorders(w, h, 19, 9, seed + 5, 0.05f);
        for (int y = 0; y < h; y++) {
            float fade = domeFade(y / (float) (h - 1));
            for (int x = 0; x < w; x++) {
                int k = y * w + x;
                float a;
                if (core) {
                    a = (float) (Math.exp(-sq(big[k] / 0.022f)) + 0.55 * Math.exp(-sq(small[k] / 0.016f)));
                } else {
                    a = (float) (0.7 * Math.exp(-big[k] / 0.075f) + 0.3 * Math.exp(-small[k] / 0.05f));
                }
                out[k] = argb(Math.min(1f, a) * fade);
            }
        }
        return out;
    }

    private static float sq(float v) { return v * v; }

    /** Distance to the nearest border between cells (F2 − F1 of a jittered grid), per pixel, bent by noise. */
    private static float[] cellBorders(int w, int h, int cellsX, int cellsY, long seed, float bend) {
        Random r = new Random(seed);
        float[][] px = new float[cellsY][cellsX], py = new float[cellsY][cellsX];
        for (int j = 0; j < cellsY; j++) for (int i = 0; i < cellsX; i++) {
            px[j][i] = i + 0.15f + r.nextFloat() * 0.7f;
            py[j][i] = j + 0.15f + r.nextFloat() * 0.7f;
        }
        Noise[] warpX = octaves(seed + 11, 4, 8, 16), warpY = octaves(seed + 23, 4, 8, 16);
        float[] out = new float[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float u = x / (float) w, v = y / (float) h;
            // bend the cells: the borders wander instead of running straight
            float gx = u * cellsX + (fbm(warpX, u, v) - 0.5f) * bend * cellsX * 2;
            float gy = v * cellsY + (fbm(warpY, u, v) - 0.5f) * bend * cellsY * 2;
            int cx = (int) Math.floor(gx), cyy = (int) Math.floor(gy);
            float f1 = Float.MAX_VALUE, f2 = Float.MAX_VALUE;
            for (int dj = -1; dj <= 1; dj++) {
                int j = cyy + dj;
                if (j < 0 || j >= cellsY) continue;
                for (int di = -1; di <= 1; di++) {
                    int i = cx + di, wi = Math.floorMod(i, cellsX);
                    float pxx = px[j][wi] + (i - wi); // the same point, one turn round when wrapping
                    float d = (float) Math.hypot(gx - pxx, gy - py[j][wi]);
                    if (d < f1) {
                        f2 = f1;
                        f1 = d;
                    } else if (d < f2) {
                        f2 = d;
                    }
                }
            }
            out[y * w + x] = f2 == Float.MAX_VALUE ? 1f : f2 - f1;
        }
        return out;
    }

    // ---- plasma -----------------------------------------------------------------------------------------------

    /** Warm plasma veins: ridged noise, bent by more noise; thin bright veins ({@code core}) or their glow. Tested. */
    public static int[] plasma(int w, int h, long seed, boolean core) {
        int[] out = new int[w * h];
        Noise[] base = octaves(seed, 3, 6, 12, 24), warp = octaves(seed + 9, 2, 4, 8);
        for (int y = 0; y < h; y++) {
            float v = y / (float) h, fade = domeFade(y / (float) (h - 1));
            for (int x = 0; x < w; x++) {
                float u = x / (float) w;
                float wu = u + (fbm(warp, u, v) - 0.5f) * 0.35f, wv = v + (fbm(warp, v, u) - 0.5f) * 0.35f;
                float n = fbm(base, wu, wv);
                float ridge = 1f - Math.abs(2f * n - 1f);
                float a = core ? (float) Math.pow(ridge, 26) * 1.15f : (float) Math.pow(ridge, 24) * 0.5f + (float) Math.pow(ridge, 60) * 0.3f;
                out[y * w + x] = argb(Math.min(1f, a) * fade);
            }
        }
        return out;
    }

    // ---- small images -----------------------------------------------------------------------------------------

    /** A four-pointed spark: a soft core with thin rays along the axes. */
    public static int[] spark(int s) {
        int[] out = new int[s * s];
        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
            float dx = (x + 0.5f) / s * 2 - 1, dy = (y + 0.5f) / s * 2 - 1;
            float r2 = dx * dx + dy * dy;
            float core = (float) Math.exp(-r2 / 0.035);
            float rays = (float) (Math.exp(-Math.abs(dy) / 0.03) * Math.exp(-Math.abs(dx) / 0.35)
                    + Math.exp(-Math.abs(dx) / 0.03) * Math.exp(-Math.abs(dy) / 0.35)) * 0.6f;
            float edge = 1 - smooth(0.8f, 1f, (float) Math.sqrt(r2));
            out[y * s + x] = argb(Math.min(1f, core + rays) * edge);
        }
        return out;
    }

    /** A meteor: a bright head on the right and a long fading tail to the left. {@code w × h}. */
    public static int[] streak(int w, int h) {
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float u = (x + 0.5f) / w, dy = ((y + 0.5f) / h * 2 - 1);
            float width = 0.18f + 0.55f * u * u; // the tail narrows away from the head
            float across = (float) Math.exp(-sq(dy / width));
            float along = (float) Math.pow(u, 2.2) * (1 - smooth(0.93f, 1f, u));
            float head = (float) Math.exp(-(sq((u - 0.9f) / 0.05f) + sq(dy / 0.3f)));
            out[y * w + x] = argb(Math.min(1f, across * along + head));
        }
        return out;
    }

    /** A thin bright ring with a soft inner and outer glow (the eclipse rim, and squashed, a tilted ring). */
    public static int[] ring(int s) {
        int[] out = new int[s * s];
        float rim = 0.6f;
        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
            float dx = (x + 0.5f) / s * 2 - 1, dy = (y + 0.5f) / s * 2 - 1;
            float r = (float) Math.sqrt(dx * dx + dy * dy);
            float line = (float) Math.exp(-sq((r - rim) / 0.025f));
            float outer = r > rim ? (float) Math.exp(-(r - rim) / 0.12f) * 0.45f : 0f;
            float inner = r < rim ? (float) Math.exp(-(rim - r) / 0.05f) * 0.25f : 0f;
            float edge = 1 - smooth(0.92f, 1f, r);
            out[y * s + x] = argb(Math.min(1f, line + outer + inner) * edge);
        }
        return out;
    }

    /** A crescent moon: the lit sliver of a disc, with a hint of the dark side. */
    public static int[] crescent(int s) {
        int[] out = new int[s * s];
        float rad = 0.82f;
        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
            float dx = (x + 0.5f) / s * 2 - 1, dy = (y + 0.5f) / s * 2 - 1;
            float r = (float) Math.sqrt(dx * dx + dy * dy);
            float disc = 1 - smooth(rad - 0.02f, rad + 0.01f, r);
            float shadow = 1 - smooth(rad - 0.03f, rad + 0.02f, (float) Math.hypot(dx + 0.32f, dy - 0.12f));
            float lit = disc * (1 - shadow);
            out[y * s + x] = argb(Math.min(1f, lit + disc * shadow * 0.07f));
        }
        return out;
    }

    /** The horizon haze: strongest at the bottom row, fading upwards. {@code w × h}. */
    public static int[] haze(int w, int h) {
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            float v = y / (float) (h - 1); // 0 top … 1 bottom
            float a = (float) Math.pow(v, 2.4) * (1 - smooth(0.9f, 1f, v) * 0.6f);
            for (int x = 0; x < w; x++) out[y * w + x] = argb(a);
        }
        return out;
    }

    /** Sparse stars: fewer and finer than the main field, for "fewer stars". */
    public static int[] sparseStars(int s, long seed) {
        float[] a = new float[s * s];
        Random rnd = new Random(seed);
        int count = s * s / 900;
        for (int i = 0; i < count; i++) {
            float cx = rnd.nextFloat() * s, cy = rnd.nextFloat() * s, bright = 0.4f + rnd.nextFloat() * 0.6f;
            float radius = 0.6f + rnd.nextFloat() * 0.7f;
            int reach = (int) Math.ceil(radius * 2.5f);
            for (int dy = -reach; dy <= reach; dy++) for (int dx = -reach; dx <= reach; dx++) {
                int x = Math.floorMod((int) cx + dx, s), y = Math.floorMod((int) cy + dy, s);
                float d = (float) Math.hypot(dx + 0.5f - (cx - (int) cx), dy + 0.5f - (cy - (int) cy));
                a[y * s + x] = Math.max(a[y * s + x], bright * (float) Math.exp(-(d * d) / (radius * radius)));
            }
        }
        int[] out = new int[s * s];
        for (int i = 0; i < out.length; i++) out[i] = argb(a[i]);
        return out;
    }
}

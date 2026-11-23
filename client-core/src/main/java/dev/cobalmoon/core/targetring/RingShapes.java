/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.targetring;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a shape (a preset outline or the player's own drawing) into flat quads in unit coordinates
 * (-1..1, centre 0,0): the ring's stroke and, separately, its inside (for the optional fill). The shape is
 * rasterised onto a fine grid with soft or hard edges and neighbouring cells merged into runs, so a ring is a
 * few hundred quads at most. Pure Java: unit-tested, and computed only when the shape changes.
 */
public final class RingShapes {
    public enum Shape { CIRCLE, HEXAGON, DIAMOND, SQUARE, STAR, HEXAGRAM, SUN, CUSTOM }

    /** Resolution of the rasterised shape (cells per side). */
    public static final int RES = 64;

    /** A quad x0..x1 × y0..y1 (unit coordinates) with a coverage alpha 0..1. */
    public record Quad(float x0, float y0, float x1, float y1, float alpha) {}

    /** The stroke and the inside of one shape. */
    public record Geometry(List<Quad> stroke, List<Quad> fill) {
        public static final Geometry EMPTY = new Geometry(List.of(), List.of());
    }

    private RingShapes() {}

    /**
     * Builds a preset. {@code thickness} is the line width as a fraction of the radius (0.02..0.35);
     * {@code smooth} softens the edges.
     */
    public static Geometry preset(Shape shape, float thickness, boolean smooth) {
        float[] stroke = new float[RES * RES], fill = new float[RES * RES];
        List<float[]> segs = segments(shape);
        float[][] poly = fillPolygon(shape);
        float half = Math.max(0.01f, thickness) / 2f;
        float aa = smooth ? 1.6f / RES * 2 : 0.5f / RES * 2; // edge width in unit coordinates
        for (int y = 0; y < RES; y++) {
            for (int x = 0; x < RES; x++) {
                float px = (x + 0.5f) / RES * 2 - 1, py = (y + 0.5f) / RES * 2 - 1;
                float d = shape == Shape.CIRCLE ? Math.abs((float) Math.hypot(px, py) - 0.88f) : distance(segs, px, py);
                stroke[y * RES + x] = edge(half - d, aa, smooth);
                boolean in = shape == Shape.CIRCLE ? Math.hypot(px, py) < 0.88f
                        : shape == Shape.SUN ? Math.hypot(px, py) < 0.52f
                        : shape == Shape.HEXAGRAM ? inside(regular(3, 0.9f, 0), px, py) || inside(regular(3, 0.9f, (float) Math.PI), px, py)
                        : inside(poly, px, py);
                fill[y * RES + x] = in ? 1f - stroke[y * RES + x] : 0f;
            }
        }
        return new Geometry(runs(stroke), runs(fill));
    }

    /** Builds the player's drawing: {@code grid} is {@link ShapeEditor#SIZE}² cells, true = drawn. */
    public static Geometry custom(boolean[] grid, boolean smooth) {
        int g = ShapeEditor.SIZE, k = RES / g;
        float[] stroke = new float[RES * RES], fill = new float[RES * RES];
        boolean[] outside = outside(grid, g);
        for (int y = 0; y < RES; y++) {
            for (int x = 0; x < RES; x++) {
                int i = (y / k) * g + x / k;
                stroke[y * RES + x] = grid[i] ? 1f : 0f;
                fill[y * RES + x] = !grid[i] && !outside[i] ? 1f : 0f;
            }
        }
        if (smooth) {
            stroke = round(stroke);
            fill = round(fill);
            for (int i = 0; i < fill.length; i++) fill[i] = Math.max(0f, fill[i] - stroke[i]);
        }
        return new Geometry(runs(stroke), runs(fill));
    }

    // ---- outlines --------------------------------------------------------------------------------------

    /** Each preset as line segments {x1, y1, x2, y2} in unit coordinates. */
    static List<float[]> segments(Shape shape) {
        List<float[]> out = new ArrayList<>();
        switch (shape) {
            case HEXAGON -> closed(out, regular(6, 0.86f, 0));
            case DIAMOND -> closed(out, regular(4, 0.88f, 0));
            case SQUARE -> closed(out, regular(4, 0.86f, (float) Math.PI / 4));
            case STAR -> closed(out, star(6, 0.9f, 0.5f));
            case HEXAGRAM -> {
                // two interlaced triangles, every edge drawn through
                closed(out, regular(3, 0.9f, 0));
                closed(out, regular(3, 0.9f, (float) Math.PI));
            }
            case SUN -> {
                // an original sun: a disc outline with twelve short, straight rays, evenly spaced
                closed(out, regular(48, 0.52f, 0));
                for (int i = 0; i < 12; i++) {
                    double a = Math.PI * 2 * i / 12;
                    float c = (float) Math.cos(a), s = (float) Math.sin(a);
                    out.add(new float[]{c * 0.66f, s * 0.66f, c * 0.92f, s * 0.92f});
                }
            }
            case CIRCLE, CUSTOM -> {
            }
        }
        return out;
    }

    private static float[][] fillPolygon(Shape shape) {
        return switch (shape) {
            case HEXAGON -> regular(6, 0.86f, 0);
            case DIAMOND -> regular(4, 0.88f, 0);
            case SQUARE -> regular(4, 0.86f, (float) Math.PI / 4);
            case STAR -> star(6, 0.9f, 0.5f);
            default -> new float[0][];
        };
    }

    public static float[][] regular(int n, float r, float phase) {
        float[][] p = new float[n][];
        for (int i = 0; i < n; i++) {
            double a = phase - Math.PI / 2 + Math.PI * 2 * i / n;
            p[i] = new float[]{(float) Math.cos(a) * r, (float) Math.sin(a) * r};
        }
        return p;
    }

    /** A star outline: {@code points} tips at radius {@code outer}, the notches between at {@code inner}. */
    public static float[][] star(int points, float outer, float inner) {
        float[][] p = new float[points * 2][];
        for (int i = 0; i < points * 2; i++) {
            double a = -Math.PI / 2 + Math.PI * i / points;
            float r = i % 2 == 0 ? outer : inner;
            p[i] = new float[]{(float) Math.cos(a) * r, (float) Math.sin(a) * r};
        }
        return p;
    }

    private static void closed(List<float[]> out, float[][] p) {
        for (int i = 0; i < p.length; i++) {
            float[] a = p[i], b = p[(i + 1) % p.length];
            out.add(new float[]{a[0], a[1], b[0], b[1]});
        }
    }

    static float distance(List<float[]> segs, float px, float py) {
        float best = Float.MAX_VALUE;
        for (float[] s : segs) {
            float dx = s[2] - s[0], dy = s[3] - s[1];
            float len2 = dx * dx + dy * dy;
            float t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - s[0]) * dx + (py - s[1]) * dy) / len2));
            float ex = s[0] + t * dx - px, ey = s[1] + t * dy - py;
            best = Math.min(best, (float) Math.sqrt(ex * ex + ey * ey));
        }
        return best;
    }

    static boolean inside(float[][] poly, float px, float py) {
        boolean in = false;
        for (int i = 0, j = poly.length - 1; i < poly.length; j = i++) {
            float[] a = poly[i], b = poly[j];
            if ((a[1] > py) != (b[1] > py) && px < (b[0] - a[0]) * (py - a[1]) / (b[1] - a[1]) + a[0]) in = !in;
        }
        return in;
    }

    private static float edge(float signed, float aa, boolean smooth) {
        if (!smooth) return signed >= 0 ? 1f : 0f;
        float t = Math.max(0f, Math.min(1f, signed / aa + 0.5f));
        return t * t * (3 - 2 * t);
    }

    // ---- the drawing --------------------------------------------------------------------------------

    /** Cells of the drawing reachable from the border through empty cells (the rest of the empty cells are "inside"). */
    static boolean[] outside(boolean[] grid, int g) {
        boolean[] seen = new boolean[g * g];
        int[] stack = new int[g * g];
        int top = 0;
        for (int i = 0; i < g; i++) {
            for (int idx : new int[]{i, (g - 1) * g + i, i * g, i * g + g - 1}) {
                if (!grid[idx] && !seen[idx]) {
                    seen[idx] = true;
                    stack[top++] = idx;
                }
            }
        }
        while (top > 0) {
            int idx = stack[--top], x = idx % g, y = idx / g;
            int[][] nb = {{x + 1, y}, {x - 1, y}, {x, y + 1}, {x, y - 1}};
            for (int[] n : nb) {
                if (n[0] < 0 || n[1] < 0 || n[0] >= g || n[1] >= g) continue;
                int j = n[1] * g + n[0];
                if (!grid[j] && !seen[j]) {
                    seen[j] = true;
                    stack[top++] = j;
                }
            }
        }
        return seen;
    }

    /** Rounds blocky edges: blur twice, then a soft threshold. */
    static float[] round(float[] in) {
        float[] a = blur(blur(in));
        float[] out = new float[a.length];
        for (int i = 0; i < a.length; i++) {
            float t = Math.max(0f, Math.min(1f, (a[i] - 0.3f) / 0.4f));
            out[i] = t * t * (3 - 2 * t);
        }
        return out;
    }

    private static float[] blur(float[] in) {
        float[] out = new float[in.length];
        for (int y = 0; y < RES; y++) {
            for (int x = 0; x < RES; x++) {
                float s = 0;
                int n = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0 || yy < 0 || xx >= RES || yy >= RES) { n++; continue; }
                        s += in[yy * RES + xx];
                        n++;
                    }
                }
                out[y * RES + x] = s / n;
            }
        }
        return out;
    }

    /** Merges each row's cells of equal (quantised) coverage into one quad. */
    static List<Quad> runs(float[] cov) {
        List<Quad> out = new ArrayList<>();
        float cell = 2f / RES;
        for (int y = 0; y < RES; y++) {
            int x = 0;
            while (x < RES) {
                int level = level(cov[y * RES + x]);
                if (level == 0) { x++; continue; }
                int start = x;
                while (x < RES && level(cov[y * RES + x]) == level) x++;
                out.add(new Quad(start * cell - 1, y * cell - 1, x * cell - 1, (y + 1) * cell - 1, level / 4f));
            }
        }
        return out;
    }

    private static int level(float c) { return Math.round(Math.max(0f, Math.min(1f, c)) * 4); }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.waypoints;

import dev.cobalmoon.api.hud.HudCanvas;

/**
 * Waypoint icons and arrows as filled polygons (one fill per row, even-odd rule), drawn in whatever units the canvas
 * is in: callers draw in real pixels so edges are crisp.
 */
public final class Shapes {
    private Shapes() {}

    /** The outline of an icon around (0, 0) with radius 1, as x, y pairs. Tested. */
    public static float[] icon(Waypoint.Icon icon) {
        return switch (icon) {
            case DIAMOND -> new float[]{0, -1, 0.8f, 0, 0, 1, -0.8f, 0};
            case SQUARE -> new float[]{-0.78f, -0.78f, 0.78f, -0.78f, 0.78f, 0.78f, -0.78f, 0.78f};
            case TRIANGLE -> new float[]{0, -1, 0.92f, 0.72f, -0.92f, 0.72f};
            case CIRCLE -> regular(20, 0.9f, 0f);
            case STAR -> star(5, 1f, 0.45f);
            case HOUSE -> new float[]{0, -1, 0.9f, -0.15f, 0.65f, -0.15f, 0.65f, 0.9f, -0.65f, 0.9f, -0.65f, -0.15f, -0.9f, -0.15f};
            case CROSS -> new float[]{-0.3f, -1, 0.3f, -1, 0.3f, -0.45f, 0.8f, -0.45f, 0.8f, 0.05f, 0.3f, 0.05f, 0.3f, 1,
                    -0.3f, 1, -0.3f, 0.05f, -0.8f, 0.05f, -0.8f, -0.45f, -0.3f, -0.45f};
            case FLAG -> new float[]{-0.7f, -1, 0.8f, -0.62f, -0.45f, -0.22f, -0.45f, 1, -0.7f, 1};
        };
    }

    /** An arrow pointing up (towards negative y). */
    public static float[] arrow() {
        return new float[]{0, -1, 0.85f, 0.75f, 0, 0.35f, -0.85f, 0.75f};
    }

    static float[] regular(int n, float r, float phase) {
        float[] p = new float[n * 2];
        for (int i = 0; i < n; i++) {
            double a = phase + i * Math.PI * 2 / n;
            p[i * 2] = (float) (Math.sin(a) * r);
            p[i * 2 + 1] = (float) (-Math.cos(a) * r);
        }
        return p;
    }

    static float[] star(int points, float outer, float inner) {
        float[] p = new float[points * 4];
        for (int i = 0; i < points * 2; i++) {
            double a = i * Math.PI / points;
            float r = i % 2 == 0 ? outer : inner;
            p[i * 2] = (float) (Math.sin(a) * r);
            p[i * 2 + 1] = (float) (-Math.cos(a) * r);
        }
        return p;
    }

    /** Fills {@code shape} scaled by {@code size}, turned by {@code radians}, centred on (cx, cy). */
    public static void fill(HudCanvas c, float[] shape, float cx, float cy, float size, float radians, int argb) {
        int n = shape.length / 2;
        float[] xs = new float[n], ys = new float[n];
        float cos = (float) Math.cos(radians), sin = (float) Math.sin(radians);
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            float x = shape[i * 2] * size, y = shape[i * 2 + 1] * size;
            xs[i] = cx + x * cos - y * sin;
            ys[i] = cy + x * sin + y * cos;
            minY = Math.min(minY, ys[i]);
            maxY = Math.max(maxY, ys[i]);
        }
        float[] hits = new float[n];
        for (int row = (int) Math.floor(minY); row <= (int) Math.ceil(maxY); row++) {
            float sy = row + 0.5f;
            int k = 0;
            for (int i = 0, j = n - 1; i < n; j = i++) {
                if ((ys[i] > sy) != (ys[j] > sy)) hits[k++] = xs[i] + (sy - ys[i]) / (ys[j] - ys[i]) * (xs[j] - xs[i]);
            }
            java.util.Arrays.sort(hits, 0, k);
            for (int i = 0; i + 1 < k; i += 2) {
                int x1 = Math.round(hits[i]), x2 = Math.round(hits[i + 1]);
                if (x2 > x1) c.fill(x1, row, x2, row + 1, argb);
            }
        }
    }
}

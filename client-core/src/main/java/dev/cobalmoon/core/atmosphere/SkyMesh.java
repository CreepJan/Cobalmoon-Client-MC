/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import java.util.HashMap;
import java.util.Map;

/**
 * Static sky geometry as quads of (x, y, z, u, v) vertices, built once and uploaded once by each version's
 * renderer (it keys its GPU buffers on these objects). Meshes are unit-sized; the per-frame model matrix
 * places, scales and turns them, which is all the animation needs.
 */
public final class SkyMesh {
    /** x, y, z, u, v per vertex; four vertices per quad. */
    public final float[] data;
    public final int vertices;
    public final String name;

    private SkyMesh(String name, float[] data) {
        this.name = name;
        this.data = data;
        this.vertices = data.length / 5;
    }

    public int quads() { return vertices / 4; }

    private static final Map<String, SkyMesh> CACHE = new HashMap<>();

    /**
     * A flat quad in the XZ plane (y = 0, x and z from -1 to 1) wound like vanilla's sun quad, so a model
     * matrix of "rotate, then translate up by the distance" puts it in the sky facing you.
     */
    public static synchronized SkyMesh quad() {
        return CACHE.computeIfAbsent("quad", k -> new SkyMesh(k, new float[]{
                -1, 0, -1, 0, 0,
                1, 0, -1, 1, 0,
                1, 0, 1, 1, 1,
                -1, 0, 1, 0, 1}));
    }

    /**
     * A sky dome of unit radius from just below the horizon to the zenith: {@code segments} around and
     * {@code rings} up. Each quad maps the whole texture (tileable textures), and every quad is emitted
     * twice with opposite windings so it shows from inside whatever the pipeline's culling.
     */
    public static synchronized SkyMesh dome(int segments, int rings) {
        return domeTiled(segments, rings, segments, rings);
    }

    /**
     * The same dome with the texture repeated {@code tilesAround} times around the horizon (a whole number, so the
     * wrap has no seam) and {@code tilesUp} times from below the horizon to the top. One tile up spans the whole
     * height: images made for it fade out at the horizon and the zenith ({@link SkyArt#domeFade}).
     */
    public static synchronized SkyMesh domeTiled(int segments, int rings, int tilesAround, float tilesUp) {
        String key = "dome" + segments + "x" + rings + (tilesAround == segments && tilesUp == rings ? "" : "t" + tilesAround + "x" + tilesUp);
        return CACHE.computeIfAbsent(key, k -> {
            if (tilesAround == segments && tilesUp == rings) return plainDome(k, segments, rings);
            float[] out = new float[segments * rings * 2 * 4 * 5];
            int i = 0;
            double minEl = Math.toRadians(-10), maxEl = Math.toRadians(88);
            for (int r = 0; r < rings; r++) {
                double e0 = minEl + (maxEl - minEl) * r / rings, e1 = minEl + (maxEl - minEl) * (r + 1) / rings;
                float v0 = tilesUp * (1f - r / (float) rings), v1 = tilesUp * (1f - (r + 1) / (float) rings);
                for (int s = 0; s < segments; s++) {
                    double a0 = 2 * Math.PI * s / segments, a1 = 2 * Math.PI * (s + 1) / segments;
                    float u0 = tilesAround * s / (float) segments, u1 = tilesAround * (s + 1) / (float) segments;
                    float[][] v = {point(a0, e0), point(a1, e0), point(a1, e1), point(a0, e1)};
                    float[][] uv = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
                    i = putQuad(out, i, v, uv, false);
                    i = putQuad(out, i, v, uv, true);
                }
            }
            return new SkyMesh(k, out);
        });
    }

    /**
     * A band all around the horizon, from 6 degrees below it to {@code topDegrees} above, on the unit sphere: u runs
     * round, v from the top (0) to the bottom (1). Double-sided.
     */
    public static synchronized SkyMesh band(int segments, int topDegrees) {
        return CACHE.computeIfAbsent("band" + segments + "x" + topDegrees, k -> {
            float[] out = new float[segments * 2 * 4 * 5];
            int i = 0;
            double e0 = Math.toRadians(-6), e1 = Math.toRadians(topDegrees);
            for (int s = 0; s < segments; s++) {
                double a0 = 2 * Math.PI * s / segments, a1 = 2 * Math.PI * (s + 1) / segments;
                float u0 = s / (float) segments, u1 = (s + 1) / (float) segments;
                float[][] v = {point(a0, e0), point(a1, e0), point(a1, e1), point(a0, e1)};
                float[][] uv = {{u0, 1}, {u1, 1}, {u1, 0}, {u0, 0}};
                i = putQuad(out, i, v, uv, false);
                i = putQuad(out, i, v, uv, true);
            }
            return new SkyMesh(k, out);
        });
    }

    /**
     * The whole sky for the procedural layers: from 12 degrees below the horizon up to the zenith, closed at the top
     * (the last ring meets in a point), so a layer computed from the view direction covers every pixel. Its positions
     * are the directions; uv is unused.
     */
    public static synchronized SkyMesh sphere(int segments, int rings) {
        return CACHE.computeIfAbsent("sphere" + segments + "x" + rings, k -> {
            float[] out = new float[segments * rings * 4 * 5];
            int i = 0;
            double minEl = Math.toRadians(-12), maxEl = Math.toRadians(90);
            for (int r = 0; r < rings; r++) {
                double e0 = minEl + (maxEl - minEl) * r / rings, e1 = minEl + (maxEl - minEl) * (r + 1) / rings;
                for (int s = 0; s < segments; s++) {
                    double a0 = 2 * Math.PI * s / segments, a1 = 2 * Math.PI * (s + 1) / segments;
                    float[][] v = {point(a0, e0), point(a1, e0), point(a1, e1), point(a0, e1)};
                    float[][] uv = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
                    i = putQuad(out, i, v, uv, true); // seen from inside
                }
            }
            return new SkyMesh(k, out);
        });
    }

    private static SkyMesh plainDome(String k, int segments, int rings) {
        {
            float[] out = new float[segments * rings * 2 * 4 * 5];
            int i = 0;
            double minEl = Math.toRadians(-10), maxEl = Math.toRadians(88);
            for (int r = 0; r < rings; r++) {
                double e0 = minEl + (maxEl - minEl) * r / rings, e1 = minEl + (maxEl - minEl) * (r + 1) / rings;
                for (int s = 0; s < segments; s++) {
                    double a0 = 2 * Math.PI * s / segments, a1 = 2 * Math.PI * (s + 1) / segments;
                    float[][] v = {point(a0, e0), point(a1, e0), point(a1, e1), point(a0, e1)};
                    float[][] uv = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
                    i = putQuad(out, i, v, uv, false);
                    i = putQuad(out, i, v, uv, true);
                }
            }
            return new SkyMesh(k, out);
        }
    }

    /**
     * An aurora curtain: an arc of {@code segments} quads across 140 degrees of azimuth, rising from 6 to
     * 46 degrees above the horizon on a unit cylinder. u runs along the arc (0..1), v from top (0) to
     * bottom (1). Double-sided like the dome.
     */
    public static synchronized SkyMesh curtain(int segments) {
        return CACHE.computeIfAbsent("curtain" + segments, k -> {
            float[] out = new float[segments * 2 * 4 * 5];
            int i = 0;
            double from = Math.toRadians(-70), to = Math.toRadians(70);
            float yLow = (float) Math.tan(Math.toRadians(6)), yHigh = (float) Math.tan(Math.toRadians(46));
            for (int s = 0; s < segments; s++) {
                double a0 = from + (to - from) * s / segments, a1 = from + (to - from) * (s + 1) / segments;
                float u0 = s / (float) segments, u1 = (s + 1) / (float) segments;
                float x0 = (float) Math.sin(a0), z0 = (float) -Math.cos(a0), x1 = (float) Math.sin(a1), z1 = (float) -Math.cos(a1);
                // a gentle wave in depth so the curtain is not a flat ribbon
                float w0 = 1f + 0.06f * (float) Math.sin(a0 * 5), w1 = 1f + 0.06f * (float) Math.sin(a1 * 5);
                float[][] v = {{x0 * w0, yLow, z0 * w0}, {x1 * w1, yLow, z1 * w1}, {x1 * w1, yHigh, z1 * w1}, {x0 * w0, yHigh, z0 * w0}};
                float[][] uv = {{u0, 1}, {u1, 1}, {u1, 0}, {u0, 0}};
                i = putQuad(out, i, v, uv, false);
                i = putQuad(out, i, v, uv, true);
            }
            return new SkyMesh(k, out);
        });
    }

    private static float[] point(double azimuth, double elevation) {
        double c = Math.cos(elevation);
        return new float[]{(float) (Math.sin(azimuth) * c), (float) Math.sin(elevation), (float) (-Math.cos(azimuth) * c)};
    }

    private static int putQuad(float[] out, int i, float[][] v, float[][] uv, boolean reverse) {
        for (int n = 0; n < 4; n++) {
            int k = reverse ? 3 - n : n;
            out[i++] = v[k][0];
            out[i++] = v[k][1];
            out[i++] = v[k][2];
            out[i++] = uv[k][0];
            out[i++] = uv[k][1];
        }
        return i;
    }
}

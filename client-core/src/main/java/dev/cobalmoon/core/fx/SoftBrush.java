/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.fx;

import dev.cobalmoon.core.landing.LandingGeometry;

/**
 * Soft shapes made of coloured quads, shared by the visual effects (Target Effects, player kill effects): ribbons with a
 * solid core, edges that fade to nothing and an optional faint halo; discs and stars that glow out from their centre.
 * Nothing pixelated. Coordinates are camera-relative, so "towards the camera" at a point P is -P.
 *
 * <p>A brush owns its scratch buffers and is reused every frame (no allocation while drawing). Subclasses fill
 * {@link #pts}, {@link #wid} and {@link #cols} and call {@link #ribbon}; {@link #quads} counts what was emitted.
 */
public abstract class SoftBrush {
    /** Detail: segments of a disc, whether the faint halo is drawn, and how strong the glow is (0..1). */
    protected int discSegs = 10;
    protected boolean halo = true;
    protected float glowAmt = 0.5f;

    // scratch, reused for every ribbon / quad
    protected final float[] q = new float[12];
    protected final float[] pts = new float[3 * 130];
    protected final int[] cols = new int[130];
    protected final float[] wid = new float[130];
    protected final float[] side = new float[3 * 130];
    protected final float[] styleBasis = new float[6], dotBasis = new float[6], sideA = new float[3], sideB = new float[3];
    protected int quads;

    /** A point of a circle (radius r around c), tilted by {@code tilt} around the x axis. */
    protected static void ringPoint(float[] dst, int i, float cx, float cy, float cz, float r, double th, float tilt, float lift) {
        float x = (float) Math.cos(th) * r, z = (float) Math.sin(th) * r;
        float y = z * (float) Math.sin(tilt);
        z = z * (float) Math.cos(tilt);
        dst[i * 3] = cx + x;
        dst[i * 3 + 1] = cy + y + lift;
        dst[i * 3 + 2] = cz + z;
    }

    /** right (3) and up (3) of the plane facing the camera at a point. */
    protected static float[] basis(float[] dst, float px, float py, float pz) {
        float len = (float) Math.sqrt(px * px + py * py + pz * pz);
        float vx = -px / Math.max(1e-4f, len), vz = -pz / Math.max(1e-4f, len);
        float rl = (float) Math.sqrt(vx * vx + vz * vz);
        float rx = rl < 1e-4f ? 1f : -vz / rl, rz = rl < 1e-4f ? 0f : vx / rl; // horizontal, across the view
        dst[0] = rx;
        dst[1] = 0f;
        dst[2] = rz;
        dst[3] = 0f;
        dst[4] = 1f;
        dst[5] = 0f;
        return dst;
    }

    protected void planar(float[] b, float cx, float cy, float cz, int i, float u, float v) {
        pts[i * 3] = cx + b[0] * u + b[3] * v;
        pts[i * 3 + 1] = cy + b[1] * u + b[4] * v;
        pts[i * 3 + 2] = cz + b[2] * u + b[5] * v;
    }

    /** A glowing disc facing the camera: bright centre, soft edge, faint halo. */
    protected void glowDot(float x, float y, float z, float r, int color, float a, LandingGeometry.Sink out) {
        if (a <= 0.004f) return;
        float[] b = basis(dotBasis, x, y, z);
        int segs = discSegs;
        int core = alpha(lerp(color, 0xFFFFFFFF, 0.55f), a), rim = alpha(color, a * 0.8f), edge = rim & 0x00FFFFFF;
        float haloR = r * (1.6f + 2.4f * glowAmt);
        int haloIn = alpha(color, a * 0.35f * glowAmt);
        for (int i = 0; i < segs; i++) {
            double t0 = Math.PI * 2 * i / segs, t1 = Math.PI * 2 * (i + 1) / segs;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0), c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            float ax = x + (b[0] * c0 + b[3] * s0) * r, ay = y + (b[1] * c0 + b[4] * s0) * r, az = z + (b[2] * c0 + b[5] * s0) * r;
            float bx = x + (b[0] * c1 + b[3] * s1) * r, by = y + (b[1] * c1 + b[4] * s1) * r, bz = z + (b[2] * c1 + b[5] * s1) * r;
            quad(out, x, y, z, x, y, z, bx, by, bz, ax, ay, az, core, core, rim, rim);
            float sr = r * 1.35f; // soft edge
            quad(out, ax, ay, az, bx, by, bz, x + (b[0] * c1 + b[3] * s1) * sr, y + (b[1] * c1 + b[4] * s1) * sr, z + (b[2] * c1 + b[5] * s1) * sr,
                    x + (b[0] * c0 + b[3] * s0) * sr, y + (b[1] * c0 + b[4] * s0) * sr, z + (b[2] * c0 + b[5] * s0) * sr, rim, rim, edge, edge);
            if (this.halo && glowAmt > 0.01f) {
                quad(out, ax, ay, az, bx, by, bz, x + (b[0] * c1 + b[3] * s1) * haloR, y + (b[1] * c1 + b[4] * s1) * haloR, z + (b[2] * c1 + b[5] * s1) * haloR,
                        x + (b[0] * c0 + b[3] * s0) * haloR, y + (b[1] * c0 + b[4] * s0) * haloR, z + (b[2] * c0 + b[5] * s0) * haloR,
                        haloIn, haloIn, haloIn & 0x00FFFFFF, haloIn & 0x00FFFFFF);
            }
        }
    }

    /** A soft star facing the camera: {@code points} long rays (2 = a diamond) with a glow at the centre. */
    protected void star(float x, float y, float z, float r, int points, int color, float a, float spin, LandingGeometry.Sink out) {
        if (a <= 0.004f) return;
        float[] b = basis(dotBasis, x, y, z);
        int core = alpha(lerp(color, 0xFFFFFFFF, 0.6f), a), tip = alpha(color, a * 0.25f);
        int rays = Math.max(2, points) * 2;
        for (int i = 0; i < rays; i++) {
            double t0 = spin + Math.PI * 2 * i / rays, t1 = spin + Math.PI * 2 * (i + 1) / rays;
            float r0 = i % 2 == 0 ? r : r * 0.32f, r1 = i % 2 == 0 ? r * 0.32f : r;
            float ax = x + (b[0] * (float) Math.cos(t0) + b[3] * (float) Math.sin(t0)) * r0, ay = y + (b[1] * (float) Math.cos(t0) + b[4] * (float) Math.sin(t0)) * r0,
                    az = z + (b[2] * (float) Math.cos(t0) + b[5] * (float) Math.sin(t0)) * r0;
            float bx = x + (b[0] * (float) Math.cos(t1) + b[3] * (float) Math.sin(t1)) * r1, by = y + (b[1] * (float) Math.cos(t1) + b[4] * (float) Math.sin(t1)) * r1,
                    bz = z + (b[2] * (float) Math.cos(t1) + b[5] * (float) Math.sin(t1)) * r1;
            int ca = i % 2 == 0 ? tip : core, cb = i % 2 == 0 ? core : tip;
            quad(out, x, y, z, x, y, z, bx, by, bz, ax, ay, az, core, core, cb, ca);
        }
        glowDot(x, y, z, r * 0.22f, color, a * 0.8f, out);
    }

    /**
     * A ribbon along the points in {@code pts} (widths in {@code wid}, colours in {@code cols}): a solid core, soft
     * edges that fade out, and a faint halo when glow is on. It faces the camera, or lies flat (ground waves). Corners
     * are mitred so polygons keep an even width.
     */
    protected void ribbon(int n, boolean closed, boolean flat, LandingGeometry.Sink out) {
        if (n < 2) return;
        for (int i = 0; i < n; i++) {
            int prev = i == 0 ? (closed ? n - 1 : 0) : i - 1, next = i == n - 1 ? (closed ? 0 : n - 1) : i + 1;
            float nx = 0, ny = 0, nz = 0;
            int segs = 0;
            if (prev != i) {
                float[] s = segmentSide(sideA, prev, i, flat);
                nx += s[0];
                ny += s[1];
                nz += s[2];
                segs++;
            }
            if (next != i) {
                float[] s = segmentSide(sideB, i, next, flat);
                if (segs > 0 && nx * s[0] + ny * s[1] + nz * s[2] < 0) { // keep both on the same side
                    s[0] = -s[0];
                    s[1] = -s[1];
                    s[2] = -s[2];
                }
                nx += s[0];
                ny += s[1];
                nz += s[2];
                segs++;
            }
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1e-5f) {
                nx = 0;
                ny = 1;
                nz = 0;
                len = 1;
            }
            float miter = segs == 2 ? Math.min(2.2f, 2f / len) : 1f; // average of two unit vectors: 1/cos(half angle)
            side[i * 3] = nx / len * miter;
            side[i * 3 + 1] = ny / len * miter;
            side[i * 3 + 2] = nz / len * miter;
        }
        int segCount = closed ? n : n - 1;
        boolean drawHalo = halo && glowAmt > 0.01f;
        for (int i = 0; i < segCount; i++) {
            int j = (i + 1) % n;
            float w0 = wid[i], w1 = wid[j];
            float f0 = Math.max(w0 * 1.1f, 0.006f), f1 = Math.max(w1 * 1.1f, 0.006f);
            int c0 = cols[i], c1 = cols[j];
            // core
            strip(out, i, j, -w0, w0, -w1, w1, c0, c0, c1, c1);
            // soft edges
            strip(out, i, j, w0, w0 + f0, w1, w1 + f1, c0, c0 & 0x00FFFFFF, c1, c1 & 0x00FFFFFF);
            strip(out, i, j, -w0 - f0, -w0, -w1 - f1, -w1, c0 & 0x00FFFFFF, c0, c1 & 0x00FFFFFF, c1);
            if (drawHalo) {
                float h0 = w0 + f0 + w0 * 4f * glowAmt, h1 = w1 + f1 + w1 * 4f * glowAmt;
                int g0 = scaleAlpha(c0, 0.3f * glowAmt), g1 = scaleAlpha(c1, 0.3f * glowAmt);
                strip(out, i, j, w0, h0, w1, h1, g0, g0 & 0x00FFFFFF, g1, g1 & 0x00FFFFFF);
                strip(out, i, j, -h0, -w0, -h1, -w1, g0 & 0x00FFFFFF, g0, g1 & 0x00FFFFFF, g1);
            }
        }
    }

    /** The unit vector across segment a→b: towards the camera's side (billboard) or horizontal (flat). */
    private float[] segmentSide(float[] segSide, int a, int b, boolean flat) {
        float tx = pts[b * 3] - pts[a * 3], ty = pts[b * 3 + 1] - pts[a * 3 + 1], tz = pts[b * 3 + 2] - pts[a * 3 + 2];
        float vx, vy, vz;
        if (flat) {
            vx = 0;
            vy = 1;
            vz = 0;
        } else { // towards the camera from the segment's middle
            vx = -(pts[a * 3] + pts[b * 3]) * 0.5f;
            vy = -(pts[a * 3 + 1] + pts[b * 3 + 1]) * 0.5f;
            vz = -(pts[a * 3 + 2] + pts[b * 3 + 2]) * 0.5f;
        }
        float sx = ty * vz - tz * vy, sy = tz * vx - tx * vz, sz = tx * vy - ty * vx;
        float l = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (l < 1e-6f) {
            segSide[0] = 0;
            segSide[1] = 1;
            segSide[2] = 0;
        } else {
            segSide[0] = sx / l;
            segSide[1] = sy / l;
            segSide[2] = sz / l;
        }
        return segSide;
    }

    /** One quad between offsets along the side vectors of points i and j. */
    private void strip(LandingGeometry.Sink out, int i, int j, float a0, float b0, float a1, float b1, int ca0, int cb0, int ca1, int cb1) {
        if (((ca0 | cb0 | ca1 | cb1) >>> 24) == 0) return;
        quad(out,
                pts[i * 3] + side[i * 3] * a0, pts[i * 3 + 1] + side[i * 3 + 1] * a0, pts[i * 3 + 2] + side[i * 3 + 2] * a0,
                pts[i * 3] + side[i * 3] * b0, pts[i * 3 + 1] + side[i * 3 + 1] * b0, pts[i * 3 + 2] + side[i * 3 + 2] * b0,
                pts[j * 3] + side[j * 3] * b1, pts[j * 3 + 1] + side[j * 3 + 1] * b1, pts[j * 3 + 2] + side[j * 3 + 2] * b1,
                pts[j * 3] + side[j * 3] * a1, pts[j * 3 + 1] + side[j * 3 + 1] * a1, pts[j * 3 + 2] + side[j * 3 + 2] * a1,
                ca0, cb0, cb1, ca1);
    }

    protected void quad(LandingGeometry.Sink out, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2,
                      float x3, float y3, float z3, int c0, int c1, int c2, int c3) {
        q[0] = x0; q[1] = y0; q[2] = z0;
        q[3] = x1; q[4] = y1; q[5] = z1;
        q[6] = x2; q[7] = y2; q[8] = z2;
        q[9] = x3; q[10] = y3; q[11] = z3;
        out.quad(q, c0, c1, c2, c3);
        quads++;
    }

    // ------------------------------------------------------------------------------------------------ colour

    /** {@code argb} with its alpha multiplied by {@code a} (0..1). */
    protected static int alpha(int argb, float a) {
        float k = Math.max(0f, Math.min(1f, a)) * ((argb >>> 24) / 255f);
        return (Math.round(k * 255) << 24) | (argb & 0xFFFFFF);
    }

    protected static int scaleAlpha(int argb, float k) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, k)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    protected static float easeOut(float x) {
        float t = Math.max(0f, Math.min(1f, x));
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    /** Colour mixing, channel by channel (alpha too). */
    protected static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int out = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            int ca = (a >>> sh) & 0xFF, cb = (b >>> sh) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << sh;
        }
        return out;
    }
}

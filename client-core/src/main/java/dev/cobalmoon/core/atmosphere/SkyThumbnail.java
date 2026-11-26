/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import java.util.Random;

/**
 * A picture of a sky for the menu, computed exactly like the game draws it: the same functions as Cobalmoon's sky
 * shader ({@code cobalmoon:core/sky_procedural}), evaluated on the CPU for each pixel of a small virtual camera looking
 * up at the sky. So a gallery card shows what you will see, at any size, without the GPU. Pure Java: runs off the
 * render thread and in tests.
 */
public final class SkyThumbnail {
    private SkyThumbnail() {}

    // ---- the shader's maths -------------------------------------------------------------------------------------

    static float fract(float v) { return v - (float) Math.floor(v); }

    static float hash13(float x, float y, float z) {
        float px = fract(x * 0.1031f), py = fract(y * 0.1031f), pz = fract(z * 0.1031f);
        float d = px * (pz + 31.32f) + py * (py + 31.32f) + pz * (px + 31.32f);
        px += d;
        py += d;
        pz += d;
        return fract((px + py) * pz);
    }

    static void hash33(float x, float y, float z, float[] out) {
        float px = fract(x * 0.1031f), py = fract(y * 0.1030f), pz = fract(z * 0.0973f);
        float d = px * (py + 33.33f) + py * (px + 33.33f) + pz * (pz + 33.33f);
        px += d;
        py += d;
        pz += d;
        out[0] = fract((px + py) * pz);
        out[1] = fract((px + px) * py);
        out[2] = fract((py + px) * px);
    }

    static float noise(float x, float y, float z) {
        float ix = (float) Math.floor(x), iy = (float) Math.floor(y), iz = (float) Math.floor(z);
        float fx = x - ix, fy = y - iy, fz = z - iz;
        float ux = fx * fx * (3 - 2 * fx), uy = fy * fy * (3 - 2 * fy), uz = fz * fz * (3 - 2 * fz);
        float a = hash13(ix, iy, iz), b = hash13(ix + 1, iy, iz), c = hash13(ix, iy + 1, iz), d = hash13(ix + 1, iy + 1, iz);
        float e = hash13(ix, iy, iz + 1), f = hash13(ix + 1, iy, iz + 1), g = hash13(ix, iy + 1, iz + 1), h = hash13(ix + 1, iy + 1, iz + 1);
        float x1 = a + (b - a) * ux, x2 = c + (d - c) * ux, x3 = e + (f - e) * ux, x4 = g + (h - g) * ux;
        float y1 = x1 + (x2 - x1) * uy, y2 = x3 + (x4 - x3) * uy;
        return y1 + (y2 - y1) * uz;
    }

    static float fbm(float x, float y, float z, int octaves) {
        float s = 0, amp = 0.5f, norm = 0;
        for (int i = 0; i < octaves; i++) {
            s += noise(x, y, z) * amp;
            norm += amp;
            amp *= 0.5f;
            x = x * 2.03f + 1.7f;
            y = y * 2.03f + 9.2f;
            z = z * 2.03f + 4.1f;
        }
        return s / norm;
    }

    /** Exact distance to the nearest border between jittered cells (the shader's cellBorder, reach 1). */
    static float cellBorder(float x, float y, float z) {
        float ix = (float) Math.floor(x), iy = (float) Math.floor(y), iz = (float) Math.floor(z);
        float fx = x - ix, fy = y - iy, fz = z - iz;
        float[] h = new float[3];
        float md = 8, mrx = 0, mry = 0, mrz = 0, mgx = 0, mgy = 0, mgz = 0;
        for (int gz = -1; gz <= 1; gz++) for (int gy = -1; gy <= 1; gy++) for (int gx = -1; gx <= 1; gx++) {
            hash33(ix + gx, iy + gy, iz + gz, h);
            float rx = gx + h[0] * 0.8f + 0.1f - fx, ry = gy + h[1] * 0.8f + 0.1f - fy, rz = gz + h[2] * 0.8f + 0.1f - fz;
            float d = rx * rx + ry * ry + rz * rz;
            if (d < md) {
                md = d;
                mrx = rx; mry = ry; mrz = rz;
                mgx = gx; mgy = gy; mgz = gz;
            }
        }
        md = 8;
        for (int gz = -1; gz <= 1; gz++) for (int gy = -1; gy <= 1; gy++) for (int gx = -1; gx <= 1; gx++) {
            float cx = mgx + gx, cy = mgy + gy, cz = mgz + gz;
            hash33(ix + cx, iy + cy, iz + cz, h);
            float rx = cx + h[0] * 0.8f + 0.1f - fx, ry = cy + h[1] * 0.8f + 0.1f - fy, rz = cz + h[2] * 0.8f + 0.1f - fz;
            float dx = rx - mrx, dy = ry - mry, dz = rz - mrz;
            float len2 = dx * dx + dy * dy + dz * dz;
            if (len2 > 0.00001f) {
                float len = (float) Math.sqrt(len2);
                md = Math.min(md, (0.5f * (mrx + rx) * dx + 0.5f * (mry + ry) * dy + 0.5f * (mrz + rz) * dz) / len);
            }
        }
        return md;
    }

    static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** A line of width w around distance d, smoothed over {@code px} (about one pixel in these units). */
    static float line(float d, float w, float px) {
        return 1f - smooth(w, w + px, d);
    }

    // ---- the picture --------------------------------------------------------------------------------------------

    /**
     * The sky {@code cfg} at time {@code t}, {@code w × h} opaque ARGB pixels, seen from a camera turned to
     * {@code yawDeg}, tilted up by {@code pitchDeg}, with a vertical field of view of {@code fovDeg}. Tested.
     */
    public static int[] render(SkyConfig cfg, int w, int h, float t, float yawDeg, float pitchDeg, float fovDeg) {
        int[] out = new int[w * h];
        SkyPreset base = cfg.base();
        float[] sky = SkyPainter.rgb(cfg.skyColor), hor = SkyPainter.rgb(cfg.horizonColor);
        float[] p1 = SkyPainter.rgb(cfg.primary), p2 = cfg.gradient ? SkyPainter.rgb(cfg.secondary) : p1;
        float k = Math.min(1.5f, cfg.intensity) * cfg.opacity;
        float bright = cfg.glow;
        double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
        float tanY = (float) Math.tan(Math.toRadians(fovDeg) / 2), tanX = tanY * w / h;
        // camera axes
        float fwdX = (float) (Math.sin(yaw) * Math.cos(pitch)), fwdY = (float) Math.sin(pitch), fwdZ = (float) (-Math.cos(yaw) * Math.cos(pitch));
        float rightX = (float) Math.cos(yaw), rightZ = (float) Math.sin(yaw);
        float upX = (float) (-Math.sin(yaw) * Math.sin(pitch)), upY = (float) Math.cos(pitch), upZ = (float) (Math.cos(yaw) * Math.sin(pitch));
        float pixel = 2f * tanY / h; // radians per pixel, roughly
        Sprites sprites = Sprites.of(cfg, t);
        float[] col = new float[3];
        for (int py = 0; py < h; py++) {
            float sy = (1f - 2f * (py + 0.5f) / h) * tanY;
            for (int pxl = 0; pxl < w; pxl++) {
                float sx = (2f * (pxl + 0.5f) / w - 1f) * tanX;
                float dx = fwdX + rightX * sx + upX * sy, dy = fwdY + upY * sy, dz = fwdZ + rightZ * sx + upZ * sy;
                float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                dx /= len; dy /= len; dz /= len;
                // the sky's own gradient, from the horizon colour up to the sky colour
                float up = smooth(-0.05f, 0.55f, dy);
                col[0] = hor[0] + (sky[0] - hor[0]) * up;
                col[1] = hor[1] + (sky[1] - hor[1]) * up;
                col[2] = hor[2] + (sky[2] - hor[2]) * up;
                if (!cfg.isVanilla()) layers(cfg, base, dx, dy, dz, t, k, bright, p1, p2, pixel, col);
                sprites.add(dx, dy, dz, pixel, col);
                if (dy < 0f) { // the ground below the horizon, like in game where the world covers it
                    float g = smooth(0f, -0.03f, dy);
                    col[0] = col[0] * (1 - g) + 0.07f * g;
                    col[1] = col[1] * (1 - g) + 0.09f * g;
                    col[2] = col[2] * (1 - g) + 0.07f * g;
                }
                out[py * w + pxl] = 0xFF000000 | (to255(col[0]) << 16) | (to255(col[1]) << 8) | to255(col[2]);
            }
        }
        return out;
    }

    private static int to255(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }

    private static void add(float[] col, float[] rgb, float a) {
        col[0] += rgb[0] * a;
        col[1] += rgb[1] * a;
        col[2] += rgb[2] * a;
    }

    /** The sky-wide layers, added like in game (same order, same strengths as {@link SkyPainter}). */
    private static void layers(SkyConfig c, SkyPreset base, float dx, float dy, float dz, float t, float k, float bright,
                               float[] p1, float[] p2, float pixel, float[] col) {
        float horizon = smooth(-0.04f, 0.16f, dy);
        if (dy < -0.04f) return;
        if (c.haze && base.uses(SkyPreset.Element.HAZE)) {
            float a = (float) Math.exp(-Math.max(dy + 0.02f, 0f) * 9f) * 0.55f * k;
            add(col, p1, a);
        }
        if (c.nebula) {
            boolean own = base == SkyPreset.NEBULA || base == SkyPreset.VOID_MOON;
            float strength = (base == SkyPreset.NEBULA ? 0.85f : base == SkyPreset.VOID_MOON ? 0.22f : 0.38f) * k * bright;
            float[] a = own ? p1 : SkyPainter.mixRgb(p1, new float[]{0.55f, 0.62f, 1f}, 0.5f);
            float[] b = own ? p2 : SkyPainter.mixRgb(p2, new float[]{0.7f, 0.5f, 1f}, 0.5f);
            float s = 1.8f * (base == SkyPreset.NEBULA ? 1f : 0.8f);
            float x = dx * s, y = dy * s, z = dz * s;
            float wx = fbm(x * 0.7f, y * 0.7f, z * 0.7f, 3) - 0.5f, wy = fbm(x * 0.7f + 4, y * 0.7f + 4, z * 0.7f + 4, 3) - 0.5f,
                    wz = fbm(x * 0.7f + 8, y * 0.7f + 8, z * 0.7f + 8, 3) - 0.5f;
            float n = fbm(x + wx * 1.3f, y + wy * 1.3f, z + wz * 1.3f, 5);
            float hue = fbm(x * 0.6f + 11, y * 0.6f + 11, z * 0.6f + 11, 3);
            float dens = smooth(0.42f, 0.82f, n), core = smooth(0.68f, 0.95f, n);
            float lanes = smooth(0.55f, 0.75f, fbm(x * 2.2f + 3, y * 2.2f + 3, z * 2.2f + 3, 3));
            float[] mix = SkyPainter.mixRgb(a, b, smooth(0.35f, 0.65f, hue));
            float v = dens * (1 - 0.6f * lanes) * strength * horizon;
            add(col, mix, v);
            add(col, new float[]{1, 1, 1}, core * 0.25f * strength * horizon);
        }
        if (c.aurora) {
            double el = Math.asin(Math.max(-1, Math.min(1, dy))), az = Math.atan2(dx, -dz);
            float baseH = 0.2f + 0.1f * (noise((float) az * 1.6f, t * 0.03f, 0) - 0.5f);
            float hgt = (float) el - baseH;
            float profile = smooth(-0.03f, 0f, hgt) * (float) Math.exp(-Math.max(hgt, 0f) / 0.22f);
            float fold = noise((float) az * 3f, t * 0.05f, 2f);
            float rays = (float) Math.pow(noise((float) az * 42f + fold * 6f, (float) el * 2f, t * 0.12f), 2);
            float patches = smooth(0.3f, 0.7f, noise((float) az * 1.2f, 5f, t * 0.02f));
            float a = profile * (0.35f + 0.9f * rays) * patches * 0.9f * k * bright * smooth(-0.02f, 0.06f, dy);
            add(col, SkyPainter.mixRgb(p1, p2, Math.max(0f, Math.min(1f, hgt / 0.35f))), a);
        }
        if (c.stars && c.starCount > 0.01f && c.starBrightness > 0.01f) {
            float[] r = new float[3], s = new float[3];
            float strength = c.opacity * Math.min(1.5f, c.intensity);
            for (int layer = 0; layer < 2; layer++) {
                float scale = 34f + layer * 41f;
                float x = dx * scale + layer * 13.7f, y = dy * scale + layer * 13.7f, z = dz * scale + layer * 13.7f;
                float cx = (float) Math.floor(x), cy = (float) Math.floor(y), cz = (float) Math.floor(z);
                hash33(cx, cy, cz, r);
                if (r[0] > 0.62f * c.starCount / (1f + layer * 0.6f)) continue;
                hash33(cx + 7.1f, cy + 7.1f, cz + 7.1f, s);
                float ddx = x - (cx + 0.25f + 0.5f * s[0]), ddy = y - (cy + 0.25f + 0.5f * s[1]), ddz = z - (cz + 0.25f + 0.5f * s[2]);
                float d2 = ddx * ddx + ddy * ddy + ddz * ddz;
                float trueRadius = 0.035f * c.starSize * (0.6f + r[1] * 1.3f);
                float radius = Math.max(trueRadius, pixel * scale * 0.9f);
                float glow = (float) Math.exp(-d2 / (radius * radius));
                float kk = (0.45f + 0.8f * r[1] * r[1]) * c.starBrightness * Math.min(1f, trueRadius * trueRadius / (radius * radius) * 1.6f);
                float[] tint = SkyPainter.mixRgb(new float[]{0.78f, 0.86f, 1f}, new float[]{1f, 0.92f, 0.8f}, r[2]);
                add(col, tint, glow * kk * strength * horizon);
            }
        }
        if (c.filaments && base.uses(SkyPreset.Element.FILAMENTS)) {
            if (base == SkyPreset.ELECTRIC_WEB) web(c, dx, dy, dz, t, p1, p2, bright, k * horizon, pixel, col);
            else plasma(c, dx, dy, dz, t, p1, p2, bright, k * horizon, col);
        }
    }

    private static void web(SkyConfig c, float dx, float dy, float dz, float t, float[] p1, float[] p2, float bright, float k,
                            float pixel, float[] col) {
        float scale = 2.4f * c.filamentDensity;
        float x = dx * scale, y = dy * scale, z = dz * scale;
        float ax = t * 0.011f, ay = t * 0.007f, az = -t * 0.009f;
        float wx = noise(x * 1.2f + ax + 3.1f, y * 1.2f + ay + 3.1f, z * 1.2f + az + 3.1f) - 0.5f;
        float wy = noise(x * 1.2f + ax + 7.7f, y * 1.2f + ay + 7.7f, z * 1.2f + az + 7.7f) - 0.5f;
        float wz = noise(x * 1.2f + ax + 1.9f, y * 1.2f + ay + 1.9f, z * 1.2f + az + 1.9f) - 0.5f;
        float jx = noise(x * 8 + ax * 3, y * 8 + ay * 3, z * 8 + az * 3) - 0.5f;
        float jy = noise(x * 8 + 5 + ax * 3, y * 8 + 5 + ay * 3, z * 8 + 5 + az * 3) - 0.5f;
        float jz = noise(x * 8 + 9 - ax, y * 8 + 9 - ay, z * 8 + 9 - az) - 0.5f;
        float qx = x + wx * 0.6f + jx * 0.045f, qy = y + wy * 0.6f + jy * 0.045f, qz = z + wz * 0.6f + jz * 0.045f;
        float e = cellBorder(qx, qy, qz), e2 = cellBorder(qx * 2.4f + 4, qy * 2.4f + 4, qz * 2.4f + 4);
        float flow = noise(x * 1.7f + t * 0.05f, y * 1.7f - t * 0.035f, z * 1.7f + t * 0.04f);
        float energy = 0.35f + 0.95f * smooth(0.3f, 0.75f, flow);
        float aa = pixel * scale * 1.2f;
        float core = line(e, 0.0035f, aa) * energy;
        float branch = line(e2, 0.0025f, aa * 2.4f) * 0.45f * smooth(0.45f, 0.8f, flow);
        float inner = (float) (Math.exp(-e * 55) * 0.75 * energy + Math.exp(-e2 * 70) * 0.25 * energy);
        float outer = (float) Math.exp(-e * 11) * 0.22f * energy;
        float[] white = SkyPainter.mixRgb(p1, new float[]{1, 1, 1}, Math.max(0f, Math.min(0.95f, 0.55f + 0.25f * bright)));
        float fil = c.filamentBrightness;
        add(col, white, (core + branch) * 1.6f * fil * k);
        add(col, p1, inner * fil * k);
        add(col, p2, outer * fil * k);
    }

    private static void plasma(SkyConfig c, float dx, float dy, float dz, float t, float[] p1, float[] p2, float bright, float k, float[] col) {
        float s = 1.6f * c.filamentDensity;
        float x = dx * s, y = dy * s, z = dz * s;
        float fx = t * 0.012f, fy = -t * 0.008f, fz = t * 0.006f;
        float wx = fbm(x + fx, y + fy, z + fz, 3) - 0.5f, wy = fbm(x + fx + 5.2f, y + fy + 5.2f, z + fz + 5.2f, 3) - 0.5f,
                wz = fbm(x + fx + 9.4f, y + fy + 9.4f, z + fz + 9.4f, 3) - 0.5f;
        float n = fbm(x * 1.4f + wx * 1.6f, y * 1.4f + wy * 1.6f, z * 1.4f + wz * 1.6f, 5);
        float ridge = 1f - Math.abs(2f * n - 1f);
        float vein = (float) Math.pow(ridge, 48);
        float glow = (float) (Math.pow(ridge, 16) * 0.32 + Math.pow(ridge, 8) * 0.025);
        float[] hot = SkyPainter.mixRgb(p1, new float[]{1f, 0.97f, 0.9f}, Math.max(0f, Math.min(0.85f, vein * 0.6f + (bright - 1f) * 0.3f)));
        float fil = c.filamentBrightness;
        add(col, hot, vein * 1.5f * fil * k);
        add(col, p2, glow * fil * k);
    }

    /** The moon, its halo and rings, sparks: small things placed in a direction, drawn like the shader's sprites. */
    private static final class Sprites {
        final java.util.List<float[]> list = new java.util.ArrayList<>(); // dir xyz, right xyz, up xyz, half size (rad), kind, style, r, g, b, strength, squash

        static Sprites of(SkyConfig c, float t) {
            Sprites s = new Sprites();
            SkyPreset base = c.base();
            float[] p1 = SkyPainter.rgb(c.primary), p2 = c.gradient ? SkyPainter.rgb(c.secondary) : p1;
            float k = Math.min(1.5f, c.intensity) * c.opacity;
            if (base.featuredMoon() && (c.moon || c.halo)) {
                float size = 9f * c.moonSize / 100f;
                float[] mc = SkyPainter.rgb(c.moonColor);
                if (c.halo) {
                    float[] hc = c.moonStyle == SkyPreset.MoonStyle.VOID ? mc : SkyPainter.mixRgb(mc, p1, 0.5f);
                    s.add(c.moonAzimuth, c.moonElevation, size * 3.3f * c.haloSize, SkyPainter.GLOW, 0, hc, 0.42f * k * c.glow, 1);
                }
                if (c.moon) {
                    float style = switch (c.moonStyle) { case CLASSIC -> 0; case COBALT -> 1; case CRESCENT -> 2; case ECLIPSED -> 3; case VOID -> 4; };
                    float[] tint = c.moonStyle == SkyPreset.MoonStyle.ECLIPSED ? SkyPainter.glowed(SkyPainter.mixRgb(mc, p1, 0.4f), c.glow) : mc;
                    float strength = style == 4 ? 0.78f : style == 3 ? 0.95f * k : 0.85f;
                    float ms = size * (style == 3 ? 1.35f : 1f);
                    if (style == 3) s.add(c.moonAzimuth, c.moonElevation, ms, SkyPainter.MOON, 5, new float[]{0.02f, 0.03f, 0.08f}, 0.92f * c.opacity, 1);
                    s.add(c.moonAzimuth, c.moonElevation, ms, SkyPainter.MOON, style, tint, strength, 1);
                    if (style == 3 && base == SkyPreset.COBALMOON) {
                        s.add(c.moonAzimuth, c.moonElevation, size * 2.9f, SkyPainter.RING, 0.6f, p2, 0.55f * k, 0.62f / 2.9f);
                    }
                }
            }
            if (c.corona) {
                s.add(15, 36, 0.4f * c.haloSize, SkyPainter.GLOW, 0, new float[]{1f, 0.72f, 0.42f}, 0.55f * k, 1);
                s.add(15, 36, 0.22f, SkyPainter.CORONA, 0, new float[]{1f, 0.93f, 0.82f}, k, 1);
            }
            if (c.particles && base.uses(SkyPreset.Element.PARTICLES)) {
                for (int i = 0; i < 14; i++) {
                    Random r = new Random(i * 104729L + 11);
                    float sz = (0.9f + r.nextFloat() * 1.3f) / 100f;
                    s.add(r.nextFloat() * 360f, 12f + r.nextFloat() * 60f, sz, SkyPainter.SPARK, 0, r.nextBoolean() ? p1 : p2,
                            0.5f * c.opacity * c.glow * (0.4f + r.nextFloat() * 0.6f), 1);
                }
            }
            return s;
        }

        void add(float az, float el, float half, int kind, float style, float[] rgb, float strength, float squash) {
            double a = Math.toRadians(az), e = Math.toRadians(el);
            float dx = (float) (Math.sin(a) * Math.cos(e)), dy = (float) Math.sin(e), dz = (float) (-Math.cos(a) * Math.cos(e));
            float rx = (float) Math.cos(a), rz = (float) Math.sin(a);
            float ux = (float) (-Math.sin(a) * Math.sin(e)), uy = (float) Math.cos(e), uz = (float) (Math.cos(a) * Math.sin(e));
            list.add(new float[]{dx, dy, dz, rx, 0, rz, ux, uy, uz, half, kind, style, rgb[0], rgb[1], rgb[2], strength, squash});
        }

        void add(float x, float y, float z, float pixel, float[] col) {
            for (float[] s : list) {
                float dot = x * s[0] + y * s[1] + z * s[2];
                if (dot <= 0.5f) continue;
                float u = (x * s[3] + y * s[4] + z * s[5]) / dot / s[9], v = (x * s[6] + y * s[7] + z * s[8]) / dot / s[9];
                if (s[16] != 1f) { // the tilted ring: turned, then flattened
                    double tilt = Math.toRadians(-18);
                    float tu = (float) (u * Math.cos(tilt) - v * Math.sin(tilt)), tv = (float) (u * Math.sin(tilt) + v * Math.cos(tilt));
                    u = tu;
                    v = tv / s[16];
                }
                if (Math.abs(u) > 1.05f || Math.abs(v) > 1.05f) continue;
                float px = pixel / s[9];
                float[] o = sprite((int) s[10], s[11], u, v, px);
                if (o == null) continue;
                float a = o[3] * s[15];
                if ((int) s[10] == SkyPainter.MOON && s[11] == 5f) { // blended: the dark disc covers the sky
                    float b = Math.min(1f, a);
                    col[0] = col[0] * (1 - b) + s[12] * b;
                    col[1] = col[1] * (1 - b) + s[13] * b;
                    col[2] = col[2] * (1 - b) + s[14] * b;
                } else {
                    col[0] += s[12] * o[0] * s[15];
                    col[1] += s[13] * o[1] * s[15];
                    col[2] += s[14] * o[2] * s[15];
                }
            }
        }

        /** The shader's sprites: rgb weights (times the tint) and alpha. Null when nothing at (u, v). */
        static float[] sprite(int kind, float style, float u, float v, float px) {
            float r = (float) Math.sqrt(u * u + v * v);
            if (kind == SkyPainter.GLOW) {
                float a = (float) Math.pow(Math.max(0, 1 - r), 2.6);
                return new float[]{a, a, a, a};
            }
            if (kind == SkyPainter.SPARK) {
                float core = (float) Math.exp(-(u * u + v * v) / 0.02);
                float rays = (float) ((Math.exp(-Math.abs(v) / 0.025) * Math.exp(-Math.abs(u) / 0.3) + Math.exp(-Math.abs(u) / 0.025) * Math.exp(-Math.abs(v) / 0.3)) * 0.55);
                float a = (core + rays) * (1 - smooth(0.8f, 1f, r));
                return new float[]{a, a, a, a};
            }
            if (kind == SkyPainter.RING) {
                float l = line(Math.abs(r - style), 0.012f, px * 1.2f);
                float soft = (float) Math.exp(-Math.abs(r - style) / 0.06) * 0.35f;
                float a = (l + soft) * (1 - smooth(0.92f, 1f, r));
                return new float[]{a, a, a, a};
            }
            if (kind == SkyPainter.CORONA) {
                float a;
                if (r < 0.3f) a = smooth(0.28f, 0.3f, r);
                else a = (float) Math.exp(-(r - 0.3f) * 7) * (0.5f + 0.9f * noise((float) Math.atan2(v, u) * 7, r * 3, 1) * (float) Math.exp(-(r - 0.3f) * 2.2f))
                        * (1 - smooth(0.9f, 1f, r));
                return new float[]{a, a, a, a};
            }
            // the moon
            float edge = px * 1.5f;
            float disc = 1 - smooth(0.82f - edge, 0.82f, r);
            if (style > 4.5f) return new float[]{0, 0, 0, disc};
            if (disc <= 0 && style < 2.5f) return null;
            float shade = 1 - 0.3f * (r / 0.82f) * (r / 0.82f);
            float mare = smooth(0.45f, 0.72f, fbm(u * 2.6f * 1.1f, v * 2.6f * 1.1f, 1.1f, 4));
            float tone = (0.92f - 0.2f * mare + 0.04f * fbm(u * 15.6f, v * 15.6f, 6, 3)) * shade;
            if (style > 1.5f && style < 2.5f) {
                float shadow = 1 - smooth(0.8f - edge, 0.82f, (float) Math.hypot(u + 0.34f, v - 0.12f));
                float a = disc * (1 - shadow * 0.93f);
                float lit = tone * disc * (1 - shadow) + disc * shadow * 0.04f;
                return new float[]{lit, lit, lit, a};
            }
            if (style > 2.5f && style < 3.5f) {
                float rim = (float) (Math.exp(-Math.pow((r - 0.82f) / 0.025f, 2)) + (r > 0.82f ? Math.exp(-(r - 0.82f) / 0.07f) * 0.5f : 0));
                float l = rim * 1.3f + tone * disc * 0.06f;
                return new float[]{l, l, l, Math.max(rim, disc * 0.06f)};
            }
            float l = tone * disc * (style > 3.5f ? 1.25f : 1f);
            return new float[]{l, l, l, disc};
        }
    }

    /** Where the camera of a card looks: towards the moon when the sky has one, otherwise to the south. */
    public static float[] view(SkyConfig c) {
        if (c.base().featuredMoon() && c.moon) return new float[]{c.moonAzimuth + 18f, Math.max(18f, c.moonElevation - 12f)};
        if (c.corona) return new float[]{15f, 26f};
        return new float[]{0f, 32f};
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.trail;

import dev.cobalmoon.core.landing.LandingGeometry;
import dev.cobalmoon.core.landing.LandingGeometry.Sink;
import dev.cobalmoon.core.render.Rainbow;

import java.util.EnumMap;
import java.util.List;

/**
 * Turns a {@link TrailPath} into coloured quads (relative to the camera): a ribbon or a soft line that always faces
 * the camera and follows a Catmull-Rom curve through the samples (so the path is smooth, without visible corners),
 * soft particles left along the way, footprints on the ground, or small symbols. Thickness, colour and opacity change
 * from the player (newest) to the tail (oldest). Pure Java (the game and the menu preview draw the same thing),
 * unit-tested, and it allocates nothing per call: one scratch array is reused, symbol outlines are cached.
 */
public final class TrailGeometry {
    public enum Style { RIBBON, LINE, PARTICLES, FOOTSTEPS, SHAPES }

    public enum ColorMode { SOLID, GRADIENT, RAINBOW }

    /** The symbols the shapes style can leave (the Landing FX outlines). */
    public enum TrailShape {
        STAR(LandingGeometry.Shape.STAR), STAR5(LandingGeometry.Shape.STAR5), DIAMOND(LandingGeometry.Shape.DIAMOND),
        HEXAGON(LandingGeometry.Shape.HEXAGON), RING(LandingGeometry.Shape.RING), HEART(LandingGeometry.Shape.HEART),
        SNOWFLAKE(LandingGeometry.Shape.SNOWFLAKE), MOON(LandingGeometry.Shape.MOON);

        final LandingGeometry.Shape shape;

        TrailShape(LandingGeometry.Shape s) { shape = s; }
    }

    /** Hard cap per frame, whatever the settings. */
    public static final int MAX_QUADS = 4000;

    public record Params(Style style, ColorMode mode, int primary, int secondary, float rainbowSeconds, float opacity,
                         float fade, float brightness, float glow, float widthStart, float widthEnd, float height,
                         float life, float density, float size, float spread, float spacing, float separation,
                         TrailShape shape) {}

    private static final float[] Q = new float[12]; // scratch quad, reused (render thread only)
    private static final EnumMap<TrailShape, List<LandingGeometry.Path>> OUTLINES = new EnumMap<>(TrailShape.class);
    private static int emitted;

    private TrailGeometry() {}

    // ---- colour and fading ------------------------------------------------------------------------------------

    /** How visible a point of age {@code f} (0 = at the player, 1 = end of life) is: fades out, faster with "fade". Tested. */
    public static float visibility(float f, float fade) {
        if (f >= 1f) return 0f;
        if (f <= 0f) return 1f;
        return (float) Math.pow(1f - f, Math.max(0.2f, fade));
    }

    /** The colour at age {@code f} along the trail, faded to {@code alpha}. Tested. */
    public static int colour(Params p, float f, float alpha, long now) {
        int base;
        switch (p.mode()) {
            case GRADIENT -> base = mix(p.primary(), p.secondary(), clamp01(f));
            case RAINBOW -> base = 0xFF000000 | (Rainbow.rgb(Rainbow.hue(now, Math.max(0.5f, p.rainbowSeconds()), f * 0.6), 0.75f, 1f) & 0xFFFFFF);
            default -> base = p.primary();
        }
        float b = p.brightness();
        int r = (base >> 16) & 0xFF, g = (base >> 8) & 0xFF, bl = base & 0xFF;
        if (b <= 1f) {
            r = Math.round(r * b); g = Math.round(g * b); bl = Math.round(bl * b);
        } else {
            float w = Math.min(1f, (b - 1f) * 0.8f);
            r = Math.round(r + (255 - r) * w); g = Math.round(g + (255 - g) * w); bl = Math.round(bl + (255 - bl) * w);
        }
        float a = clamp01(alpha * p.opacity()) * ((p.mode() == ColorMode.RAINBOW ? 255 : base >>> 24) / 255f);
        return (Math.min(255, Math.round(a * 255)) << 24) | (r << 16) | (g << 8) | bl;
    }

    static int mix(int a, int b, float t) {
        int out = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            int ca = (a >>> sh) & 0xFF, cb = (b >>> sh) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << sh;
        }
        return out;
    }

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

    // ---- building ---------------------------------------------------------------------------------------------

    /** Reads point i of the trail, where i == size is the player's position now ({@code head}). */
    private static final class Pts {
        TrailPath path;
        boolean head;
        double hx, hy, hz;
        long now;

        int n() { return path.size() + (head ? 1 : 0); }

        double x(int i) { return i < path.size() ? path.x(i) : hx; }

        double y(int i) { return i < path.size() ? path.y(i) : hy; }

        double z(int i) { return i < path.size() ? path.z(i) : hz; }

        long t(int i) { return i < path.size() ? path.time(i) : now; }

        /** Whether i joins i−1 (same piece). */
        boolean joined(int i) { return i > 0 && (i >= path.size() || !path.breakBefore(i)); }
    }

    private static final Pts PTS = new Pts();

    /**
     * Emits the trail. {@code head} is the player's position now (NaN x: none), joined to the newest sample so the
     * trail starts right at the player; {@code cam} the camera position (vertices are relative to it, and ribbons,
     * particles and symbols face it). Returns the number of quads.
     */
    public static int build(Params p, TrailPath path, long now, double hx, double hy, double hz,
                            double cx, double cy, double cz, Sink sink) {
        emitted = 0;
        if (path.size() == 0 && Double.isNaN(hx)) return 0;
        Pts pts = PTS;
        pts.path = path;
        pts.head = !Double.isNaN(hx) && path.size() > 0;
        pts.hx = hx;
        pts.hy = hy;
        pts.hz = hz;
        pts.now = now;
        float life = Math.max(0.05f, p.life());
        switch (p.style()) {
            case RIBBON -> {
                if (p.glow() > 0.01f) band(p, pts, now, life, cx, cy, cz, 1f + 1.5f * p.glow(), 0.28f * p.glow(), sink);
                band(p, pts, now, life, cx, cy, cz, 1f, 1f, sink);
            }
            case LINE -> {
                band(p, pts, now, life, cx, cy, cz, 1.4f, 0.22f + 0.3f * p.glow(), sink);
                band(p, pts, now, life, cx, cy, cz, 0.35f, 1f, sink);
            }
            case PARTICLES -> particles(p, pts, now, life, cx, cy, cz, sink);
            case FOOTSTEPS -> steps(p, pts, now, life, cx, cy, cz, sink, false);
            case SHAPES -> steps(p, pts, now, life, cx, cy, cz, sink, true);
        }
        return emitted;
    }

    private static void emit(Sink sink, int c0, int c1, int c2, int c3) {
        if (emitted >= MAX_QUADS || ((c0 | c1 | c2 | c3) >>> 24) == 0) return;
        emitted++;
        sink.quad(Q, c0, c1, c2, c3);
    }

    private static float age(long now, long t, float life) {
        return clamp01((now - t) / 1e9f / life);
    }

    /**
     * A camera-facing band along a Catmull-Rom curve through the samples: each piece is cut into short steps (more for
     * longer pieces), so the band bends smoothly however few samples there are.
     */
    private static void band(Params p, Pts pts, long now, float life, double cx, double cy, double cz,
                             float widthMul, float alphaMul, Sink sink) {
        int n = pts.n();
        float h = p.height();
        // previous edge (left, right) and colour
        float plx = 0, ply = 0, plz = 0, prx = 0, pry = 0, prz = 0;
        int pc = 0;
        boolean havePrev = false;
        for (int i = 1; i < n; i++) {
            if (!pts.joined(i)) {
                havePrev = false;
                continue;
            }
            int i0 = pts.joined(i - 1) ? i - 2 : i - 1, i3 = i + 1 < n && pts.joined(i + 1) ? i + 1 : i;
            double x0 = pts.x(i0), y0 = pts.y(i0), z0 = pts.z(i0), x1 = pts.x(i - 1), y1 = pts.y(i - 1), z1 = pts.z(i - 1);
            double x2 = pts.x(i), y2 = pts.y(i), z2 = pts.z(i), x3 = pts.x(i3), y3 = pts.y(i3), z3 = pts.z(i3);
            double len = Math.sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1) + (z2 - z1) * (z2 - z1));
            int m = (int) Math.max(1, Math.min(6, Math.ceil(len / 0.2)));
            float a1 = age(now, pts.t(i - 1), life), a2 = age(now, pts.t(i), life);
            for (int s = havePrev ? 1 : 0; s <= m; s++) {
                double t = s / (double) m, t2 = t * t, t3 = t2 * t;
                double px = cr(x0, x1, x2, x3, t, t2, t3), py = cr(y0, y1, y2, y3, t, t2, t3) + h, pz = cr(z0, z1, z2, z3, t, t2, t3);
                double tx = crd(x0, x1, x2, x3, t, t2), ty = crd(y0, y1, y2, y3, t, t2), tz = crd(z0, z1, z2, z3, t, t2);
                double vx = cx - px, vy = cy - py, vz = cz - pz;
                // side = tangent × to-camera, so the band always shows its face
                double sx = ty * vz - tz * vy, sy = tz * vx - tx * vz, sz = tx * vy - ty * vx;
                double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
                if (sl < 1e-6) { sx = 1; sy = 0; sz = 0; sl = 1; }
                float f = (float) (a1 + (a2 - a1) * t);
                float w = (p.widthStart() + (p.widthEnd() - p.widthStart()) * f) * widthMul / 2f;
                float k = (float) (w / sl);
                float lx = (float) (px - cx - sx * k), ly = (float) (py - cy - sy * k), lz = (float) (pz - cz - sz * k);
                float rx = (float) (px - cx + sx * k), ry = (float) (py - cy + sy * k), rz = (float) (pz - cz + sz * k);
                int c = colour(p, f, visibility(f, p.fade()) * alphaMul, now);
                if (havePrev) {
                    Q[0] = plx; Q[1] = ply; Q[2] = plz; Q[3] = prx; Q[4] = pry; Q[5] = prz;
                    Q[6] = rx; Q[7] = ry; Q[8] = rz; Q[9] = lx; Q[10] = ly; Q[11] = lz;
                    emit(sink, pc, pc, c, c);
                }
                plx = lx; ply = ly; plz = lz; prx = rx; pry = ry; prz = rz;
                pc = c;
                havePrev = true;
            }
        }
    }

    private static double cr(double p0, double p1, double p2, double p3, double t, double t2, double t3) {
        return 0.5 * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
    }

    private static double crd(double p0, double p1, double p2, double p3, double t, double t2) {
        return 0.5 * ((-p0 + p2) + 2 * (2 * p0 - 5 * p1 + 4 * p2 - p3) * t + 3 * (-p0 + 3 * p1 - 3 * p2 + p3) * t2);
    }

    /** Soft glints left along the path: "density" per block, scattered by "spread", rising slowly as they fade. */
    private static void particles(Params p, Pts pts, long now, float life, double cx, double cy, double cz, Sink sink) {
        TrailPath path = pts.path;
        for (int i = 0; i < path.size(); i++) {
            double seg = i > 0 && !path.breakBefore(i) ? path.dist(i) - path.dist(i - 1) : 0.1;
            double expected = Math.min(4, p.density() * seg);
            long id = path.id(i);
            int count = (int) expected + (rand(id, 1) < expected - Math.floor(expected) ? 1 : 0);
            float f = age(now, path.time(i), life);
            if (f >= 1f) continue;
            for (int k = 0; k < count; k++) {
                double px = path.x(i) + (rand(id, 10 + k * 4) * 2 - 1) * p.spread();
                double py = path.y(i) + p.height() + (rand(id, 11 + k * 4) * 2 - 1) * p.spread() * 0.6 + f * 0.35;
                double pz = path.z(i) + (rand(id, 12 + k * 4) * 2 - 1) * p.spread();
                float s = p.size() * (0.6f + 0.6f * rand(id, 13 + k * 4)) * (1f - 0.5f * f);
                int c = colour(p, f, visibility(f, p.fade()), now);
                billboardDiamond(px, py, pz, s, cx, cy, cz, c, sink);
            }
        }
    }

    private static void billboardDiamond(double px, double py, double pz, float s, double cx, double cy, double cz, int c, Sink sink) {
        double vx = cx - px, vy = cy - py, vz = cz - pz;
        double l = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (l < 1e-6) return;
        vx /= l; vy /= l; vz /= l;
        double rx = vz, rz = -vx, rl = Math.sqrt(rx * rx + rz * rz); // right = to-camera × up
        if (rl < 1e-4) { rx = 1; rz = 0; rl = 1; }
        rx /= rl; rz /= rl;
        // up = right × to-camera (right is horizontal)
        double ux = -rz * vy, uy = rz * vx - rx * vz, uz = rx * vy;
        float ox = (float) (px - cx), oy = (float) (py - cy), oz = (float) (pz - cz);
        int tip = c & 0x00FFFFFF | (((c >>> 24) / 3) << 24);
        Q[0] = ox - (float) rx * s; Q[1] = oy; Q[2] = oz - (float) rz * s;
        Q[3] = ox + (float) ux * s; Q[4] = oy + (float) uy * s; Q[5] = oz + (float) uz * s;
        Q[6] = ox + (float) rx * s; Q[7] = oy; Q[8] = oz + (float) rz * s;
        Q[9] = ox - (float) ux * s; Q[10] = oy - (float) uy * s; Q[11] = oz - (float) uz * s;
        emit(sink, tip, c, tip, c);
    }

    /**
     * Footprints (left, right, left…) on the ground every "spacing" blocks walked, or small symbols at that spacing.
     * Placed by distance walked, so they stay where they were left and never pile up when you stop.
     */
    private static void steps(Params p, Pts pts, long now, float life, double cx, double cy, double cz, Sink sink, boolean symbols) {
        TrailPath path = pts.path;
        double spacing = Math.max(0.2, p.spacing());
        for (int i = 1; i < path.size(); i++) {
            if (path.breakBefore(i)) continue;
            if (!symbols && !path.onGround(i)) continue; // no footprints in the air
            double d1 = path.dist(i - 1), d2 = path.dist(i);
            long k1 = (long) Math.floor(d1 / spacing), k2 = (long) Math.floor(d2 / spacing);
            for (long k = k1 + 1; k <= k2 && k <= k1 + 3; k++) {
                double t = (k * spacing - d1) / Math.max(1e-6, d2 - d1);
                double px = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double py = path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t;
                double pz = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                long when = path.time(i - 1) + (long) ((path.time(i) - path.time(i - 1)) * t);
                float f = age(now, when, life);
                if (f >= 1f) continue;
                int c = colour(p, f, visibility(f, p.fade()), now);
                double dx = path.x(i) - path.x(i - 1), dz = path.z(i) - path.z(i - 1), dl = Math.sqrt(dx * dx + dz * dz);
                if (dl < 1e-6) { dx = 0; dz = 1; dl = 1; }
                dx /= dl;
                dz /= dl;
                if (symbols) symbol(p, px, py + p.height(), pz, k, cx, cy, cz, c, sink);
                else footprint(p, px, py, pz, dx, dz, (k & 1) == 0, cx, cy, cz, c, sink);
            }
        }
    }

    private static void footprint(Params p, double px, double py, double pz, double fx, double fz, boolean left,
                                  double cx, double cy, double cz, int c, Sink sink) {
        double sx = -fz, sz = fx; // to the side
        double off = p.separation() / 2 * (left ? 1 : -1);
        double ox = px + sx * off - cx, oz = pz + sz * off - cz;
        float y = (float) (py + 0.012 - cy);
        float s = p.size();
        rect(ox + fx * 0.05 * s, y, oz + fz * 0.05 * s, fx, fz, 0.06 * s, 0.13 * s, c, sink); // sole
        rect(ox - fx * 0.15 * s, y, oz - fz * 0.15 * s, fx, fz, 0.05 * s, 0.055 * s, c, sink); // heel
    }

    /** A flat rectangle at (x, y, z), half-width {@code hw} across and half-length {@code hl} along (fx, fz). */
    private static void rect(double x, float y, double z, double fx, double fz, double hw, double hl, int c, Sink sink) {
        double ax = fx * hl, az = fz * hl, bx = -fz * hw, bz = fx * hw;
        Q[0] = (float) (x - ax - bx); Q[1] = y; Q[2] = (float) (z - az - bz);
        Q[3] = (float) (x - ax + bx); Q[4] = y; Q[5] = (float) (z - az + bz);
        Q[6] = (float) (x + ax + bx); Q[7] = y; Q[8] = (float) (z + az + bz);
        Q[9] = (float) (x + ax - bx); Q[10] = y; Q[11] = (float) (z + az - bz);
        emit(sink, c, c, c, c);
    }

    private static List<LandingGeometry.Path> outline(TrailShape s) {
        return OUTLINES.computeIfAbsent(s, k -> LandingGeometry.outline(k.shape));
    }

    /** A small symbol facing the camera, each one turned a little more than the last. */
    private static void symbol(Params p, double px, double py, double pz, long k, double cx, double cy, double cz, int c, Sink sink) {
        double vx = cx - px, vy = cy - py, vz = cz - pz;
        double l = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (l < 1e-6) return;
        vx /= l; vy /= l; vz /= l;
        double rx = vz, rz = -vx, rl = Math.sqrt(rx * rx + rz * rz);
        if (rl < 1e-4) { rx = 1; rz = 0; rl = 1; }
        rx /= rl; rz /= rl;
        double ux = -rz * vy, uy = rz * vx - rx * vz, uz = rx * vy;
        float r = Math.max(0.05f, p.size());
        float w = Math.max(0.015f, r * 0.14f);
        double rot = k * 0.55, cs = Math.cos(rot), sn = Math.sin(rot);
        float ox = (float) (px - cx), oy = (float) (py - cy), oz = (float) (pz - cz);
        for (LandingGeometry.Path path : outline(p.shape())) {
            float[][] pp = path.pts();
            int segs = path.closed() ? pp.length : pp.length - 1;
            for (int j = 0; j < segs; j++) {
                float[] a = pp[j], b = pp[(j + 1) % pp.length];
                double au = (a[0] * cs - a[1] * sn) * r, av = -(a[0] * sn + a[1] * cs) * r;
                double bu = (b[0] * cs - b[1] * sn) * r, bv = -(b[0] * sn + b[1] * cs) * r;
                double du = bu - au, dv = bv - av, dl = Math.sqrt(du * du + dv * dv);
                if (dl < 1e-6) continue;
                double nu = -dv / dl * w / 2, nv = du / dl * w / 2;
                double eu = du / dl * w / 2, ev = dv / dl * w / 2; // a little longer so corners close
                corner(0, ox, oy, oz, au - eu - nu, av - ev - nv, rx, rz, ux, uy, uz);
                corner(3, ox, oy, oz, au - eu + nu, av - ev + nv, rx, rz, ux, uy, uz);
                corner(6, ox, oy, oz, bu + eu + nu, bv + ev + nv, rx, rz, ux, uy, uz);
                corner(9, ox, oy, oz, bu + eu - nu, bv + ev - nv, rx, rz, ux, uy, uz);
                emit(sink, c, c, c, c);
            }
        }
    }

    private static void corner(int o, float ox, float oy, float oz, double u, double v, double rx, double rz, double ux, double uy, double uz) {
        Q[o] = (float) (ox + rx * u + ux * v);
        Q[o + 1] = (float) (oy + uy * v);
        Q[o + 2] = (float) (oz + rz * u + uz * v);
    }

    /** A repeatable random number 0..1 for (seed, salt). */
    static float rand(long seed, int salt) {
        long z = seed * 0x9E3779B97F4A7C15L + salt * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 40) / (float) (1L << 24);
    }
}

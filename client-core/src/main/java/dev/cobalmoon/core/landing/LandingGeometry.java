/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.landing;

import dev.cobalmoon.core.targetring.RingShapes;

import java.util.ArrayList;
import java.util.List;

/**
 * The Landing FX wave at a moment of its life, as coloured quads in blocks around the landing point (x, z on the
 * ground, y up): the expanding symbol (with its soft glow and its spin), the radial lines, the sparkles (turned to the
 * viewer), little cubes thrown outwards for the block shape, or the tops of the surrounding blocks lighting up as a
 * shock wave passes. Pure Java, so the game and the menu preview draw exactly the same thing, and it is unit-tested.
 * Never more than {@link #MAX_QUADS} quads per wave.
 */
public final class LandingGeometry {
    public enum Shape {
        CIRCLE, RING, DOUBLE_RING, TRIANGLE, SQUARE, DIAMOND, PENTAGON, HEXAGON, OCTAGON,
        /** The six-pointed star: two hollow triangles, one pointing each way. */
        STAR, STAR5, STAR8, SUN, MOON, HEART, SNOWFLAKE, CROSS, SPIRAL,
        BLOCKS, GROUND_WAVE;

        /** Whether it is a drawn symbol (can spin), not cubes or lit blocks. */
        public boolean symbol() { return this != BLOCKS && this != GROUND_WAVE; }
    }

    public enum ColorMode { SOLID, GRADIENT }

    /** How the symbol turns while it spreads. */
    public enum Spin { NONE, CLOCKWISE, COUNTER_CLOCKWISE, ALTERNATE, WOBBLE }

    /** How the lit blocks of the ground wave look. */
    public enum TileStyle { FULL, OUTLINE, CHECKER }

    /** Hard cap per wave, whatever the settings. */
    public static final int MAX_QUADS = 1600;

    public record Params(Shape shape, float startSize, float maxRadius, float duration, float speed, float thickness,
                         int rings, int lines, int sparkles, int blocks, float rotationDeg, float height,
                         ColorMode mode, int primary, int secondary, float opacity, float brightness, float glow,
                         float intensity, Spin spin, float spinSpeed, boolean slowSpin,
                         float waveRange, float band, TileStyle tiles, float trail) {
        /** How far it reaches from the landing point (blocks). */
        public float reach() { return shape == Shape.GROUND_WAVE ? waveRange : maxRadius; }
    }

    /** Receives one quad: four corners (x, y, z each) and their colours (ARGB). */
    public interface Sink {
        void quad(float[] xyz, int c0, int c1, int c2, int c3);
    }

    /** A line through points; closed lines join their last point to the first. */
    public record Path(float[][] pts, boolean closed) {}

    private LandingGeometry() {}

    // ---- timing -------------------------------------------------------------------------------------------

    /** How far the wave has grown (0..1) at progress {@code p}: fast first, then slowing ("speed" = how fast). Tested. */
    public static float ease(float p, float speed) {
        p = clamp01(p);
        return 1f - (float) Math.pow(1f - p, 1f + Math.max(0.1f, speed));
    }

    /** Visibility over a life (0..1): a quick fade in, then a long fade out to nothing. Tested. */
    public static float fade(float p) {
        if (p <= 0f || p >= 1f) return 0f;
        return Math.min(1f, p / 0.08f) * (float) Math.pow(1f - p, 1.4f);
    }

    /** Ring {@code i} of {@code n} starts a little later than the one before. */
    static float ringProgress(float t, float duration, int i, int n) {
        float stagger = duration * 0.15f;
        float life = Math.max(0.05f, duration - stagger * (n - 1));
        return (t - stagger * i) / life;
    }

    /**
     * The symbol's turn (radians) {@code t} seconds in, for ring {@code ring}: none, one way, the other, every other
     * ring the other way, or rocking back and forth; slowing to a stop by the end when asked. Tested.
     */
    public static float spinAngle(Params p, float t, int ring) {
        if (p.spin() == Spin.NONE || p.spinSpeed() <= 0f || t <= 0f) return 0f;
        float dur = Math.max(0.05f, p.duration());
        float tt = Math.min(t, dur);
        // with slowing, the speed falls evenly to zero: the turn so far is t·(1 − t/2d)
        float elapsed = p.slowSpin() ? tt * (1f - tt / (2f * dur)) : tt;
        float deg = p.spinSpeed() * elapsed;
        return (float) Math.toRadians(switch (p.spin()) {
            case CLOCKWISE -> -deg;
            case COUNTER_CLOCKWISE -> deg;
            case ALTERNATE -> ring % 2 == 0 ? -deg : deg;
            case WOBBLE -> Math.min(45f, p.spinSpeed() / 4f) * (float) Math.sin(tt * Math.PI * 3)
                    * (p.slowSpin() ? 1f - tt / dur : 1f);
            case NONE -> 0f;
        });
    }

    // ---- colours ------------------------------------------------------------------------------------------

    /** The colour at {@code t} (0 = primary, 1 = secondary in gradient mode), lit and faded. Tested. */
    public static int colour(Params p, float t, float alpha) {
        int base = p.mode() == ColorMode.GRADIENT ? mix(p.primary(), p.secondary(), clamp01(t)) : p.primary();
        float b = p.brightness();
        int r = (base >> 16) & 0xFF, g = (base >> 8) & 0xFF, bl = base & 0xFF;
        if (b <= 1f) {
            r = Math.round(r * b); g = Math.round(g * b); bl = Math.round(bl * b);
        } else { // brighter: towards white
            float w = Math.min(1f, (b - 1f) * 0.8f);
            r = Math.round(r + (255 - r) * w); g = Math.round(g + (255 - g) * w); bl = Math.round(bl + (255 - bl) * w);
        }
        float a = clamp01(alpha * p.opacity() * Math.min(1.25f, p.intensity())) * ((base >>> 24) / 255f);
        return (Math.min(255, Math.round(a * 255)) << 24) | (r << 16) | (g << 8) | bl;
    }

    /** The average of two ARGB colours (the menu preview fills a quad with one colour). */
    public static int mixArgb(int a, int b) { return mix(a, b, 0.5f); }

    static int mix(int a, int b, float t) {
        int out = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            int ca = (a >>> sh) & 0xFF, cb = (b >>> sh) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << sh;
        }
        return out;
    }

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

    // ---- the symbols --------------------------------------------------------------------------------------

    private static Path closed(float[][] p) { return new Path(p, true); }

    private static Path open(float[]... p) { return new Path(p, false); }

    /** The symbol's lines within the unit circle ("up" of the symbol towards −z), or null for cubes and lit blocks. Tested. */
    public static List<Path> outline(Shape s) {
        List<Path> out = new ArrayList<>();
        switch (s) {
            case CIRCLE, RING -> out.add(closed(RingShapes.regular(48, 1f, 0)));
            case DOUBLE_RING -> {
                out.add(closed(RingShapes.regular(48, 1f, 0)));
                out.add(closed(RingShapes.regular(40, 0.74f, 0)));
            }
            case TRIANGLE -> out.add(closed(RingShapes.regular(3, 1f, 0)));
            case SQUARE -> out.add(closed(RingShapes.regular(4, 1f, (float) Math.PI / 4)));
            case DIAMOND -> out.add(closed(RingShapes.regular(4, 1f, 0)));
            case PENTAGON -> out.add(closed(RingShapes.regular(5, 1f, 0)));
            case HEXAGON -> out.add(closed(RingShapes.regular(6, 1f, 0)));
            case OCTAGON -> out.add(closed(RingShapes.regular(8, 1f, (float) Math.PI / 8)));
            case STAR -> { // two hollow triangles crossing, as in the usual six-pointed star
                out.add(closed(RingShapes.regular(3, 1f, 0)));
                out.add(closed(RingShapes.regular(3, 1f, (float) Math.PI)));
            }
            case STAR5 -> out.add(closed(RingShapes.star(5, 1f, 0.42f)));
            case STAR8 -> out.add(closed(RingShapes.star(8, 1f, 0.62f)));
            case SUN -> {
                out.add(closed(RingShapes.regular(40, 0.55f, 0)));
                for (int i = 0; i < 12; i++) {
                    double a = Math.PI * 2 * i / 12;
                    float c = (float) Math.cos(a), sn = (float) Math.sin(a);
                    out.add(open(new float[]{c * 0.7f, sn * 0.7f}, new float[]{c, sn}));
                }
            }
            case MOON -> out.add(closed(crescent()));
            case HEART -> out.add(closed(heart()));
            case SNOWFLAKE -> {
                for (int i = 0; i < 6; i++) {
                    double a = -Math.PI / 2 + Math.PI * 2 * i / 6;
                    float c = (float) Math.cos(a), sn = (float) Math.sin(a);
                    out.add(open(new float[]{0, 0}, new float[]{c, sn}));
                    for (int side = -1; side <= 1; side += 2) {
                        double b = a + side * Math.PI / 4;
                        float bx = c * 0.55f, bz = sn * 0.55f;
                        out.add(open(new float[]{bx, bz}, new float[]{bx + (float) Math.cos(b) * 0.3f, bz + (float) Math.sin(b) * 0.3f}));
                    }
                }
            }
            case CROSS -> {
                float k = 0.27f, e = 0.96f; // arm half-width and length, so the arm corners stay inside the circle
                out.add(closed(new float[][]{{k, -e}, {k, -k}, {e, -k}, {e, k}, {k, k}, {k, e}, {-k, e}, {-k, k}, {-e, k}, {-e, -k}, {-k, -k}, {-k, -e}}));
            }
            case SPIRAL -> {
                float[][] p = new float[72][];
                for (int i = 0; i < p.length; i++) {
                    float f = i / (float) (p.length - 1);
                    double a = -Math.PI / 2 + f * Math.PI * 2 * 2.5;
                    float r = 0.12f + 0.88f * f;
                    p[i] = new float[]{(float) Math.cos(a) * r, (float) Math.sin(a) * r};
                }
                out.add(new Path(p, false));
            }
            case BLOCKS, GROUND_WAVE -> {
                return null;
            }
        }
        return out;
    }

    /** A crescent: the unit disc with a smaller disc taken out of one side. */
    private static float[][] crescent() {
        // outer circle r=1 at the origin; cut circle r=0.82 at (0.42, 0): they meet where cos θ = 0.6
        List<float[]> p = new ArrayList<>();
        double t0 = Math.acos(0.6);
        for (int i = 0; i <= 28; i++) {
            double a = t0 + (Math.PI * 2 - 2 * t0) * i / 28;
            p.add(new float[]{(float) Math.cos(a), (float) Math.sin(a)});
        }
        double phi = Math.atan2(0.8, 0.6 - 0.42);
        for (int i = 1; i < 22; i++) { // back along the cut, through its far side
            double a = (Math.PI * 2 - phi) - (Math.PI * 2 - 2 * phi) * i / 22;
            p.add(new float[]{0.42f + 0.82f * (float) Math.cos(a), 0.82f * (float) Math.sin(a)});
        }
        // turned so it opens to the right of "up"
        float[][] out = new float[p.size()][];
        for (int i = 0; i < out.length; i++) out[i] = new float[]{p.get(i)[1], -p.get(i)[0]};
        return out;
    }

    private static float[][] heart() {
        float[][] p = new float[48][];
        for (int i = 0; i < p.length; i++) {
            double t = Math.PI * 2 * i / p.length;
            double x = 16 * Math.pow(Math.sin(t), 3);
            double y = 13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t);
            p[i] = new float[]{(float) (x / 17), (float) (-(y + 2.5) / 17)};
        }
        float far = 0f; // fitted into the unit circle, like every other symbol
        for (float[] q : p) far = Math.max(far, (float) Math.hypot(q[0], q[1]));
        for (float[] q : p) { q[0] /= far; q[1] /= far; }
        return p;
    }

    // ---- building -----------------------------------------------------------------------------------------

    /** A counting sink that stops at the cap. */
    private static final class Capped implements Sink {
        final Sink out;
        int n;

        Capped(Sink out) { this.out = out; }

        @Override
        public void quad(float[] xyz, int c0, int c1, int c2, int c3) {
            if (n >= MAX_QUADS) return;
            if ((c0 | c1 | c2 | c3) >>> 24 == 0) return; // fully transparent: nothing to draw
            n++;
            out.quad(xyz, c0, c1, c2, c3);
        }
    }

    /** Whether the wave is still showing {@code t} seconds after landing. */
    public static boolean alive(Params p, float t) { return t >= 0 && t < p.duration(); }

    /**
     * Emits the wave {@code t} seconds after landing. {@code facing} turns the symbol (radians, 0 = none);
     * {@code tiles} are the tops of the blocks around for the ground wave ({x, y, z, parity} relative to the landing
     * point; null = flat ground); {@code view} is the unit direction from the landing point to the camera (sparkles
     * face it); {@code seed} varies sparkles, lines and cubes between landings. Returns the number of quads.
     */
    public static int build(Params p, float t, long seed, float facing, float[][] tiles, float[] view, Sink sink) {
        Capped out = new Capped(sink);
        if (!alive(p, t)) return 0;
        float dur = Math.max(0.05f, p.duration());
        float prog = t / dur;
        float rot = (float) Math.toRadians(p.rotationDeg()) + facing;
        float start = Math.max(0.05f, Math.min(p.startSize(), p.maxRadius()));
        float max = Math.max(start, p.maxRadius());
        float r0 = start + (max - start) * ease(prog, p.speed()); // the leading wave's radius
        float y = p.height();

        if (p.shape() == Shape.GROUND_WAVE) {
            ground(out, p, prog, tiles == null ? flatTiles(p.waveRange()) : tiles, y);
            r0 = p.waveRange() * ease(prog, p.speed());
        }
        List<Path> paths = outline(p.shape());
        if (paths != null) {
            int n = Math.max(1, Math.min(4, p.rings()));
            for (int i = 0; i < n; i++) {
                float rp = ringProgress(t, dur, i, n);
                if (rp <= 0f || rp >= 1f) continue;
                float radius = start + (max - start) * ease(rp, p.speed());
                float a = fade(rp) * (1f - 0.18f * i);
                float w = Math.max(0.01f, p.thickness() * (1f - 0.45f * rp));
                float ang = rot + spinAngle(p, t, i);
                if (p.shape() == Shape.CIRCLE && i == 0) disc(out, p, paths.get(0).pts(), radius, y - 0.002f, a);
                for (Path path : paths) {
                    if (p.glow() > 0.01f) { // soft luminous blur: wider, fainter copies underneath
                        stroke(out, p, path, radius, ang, y - 0.001f, w * (1f + 5f * p.glow()), a * 0.14f * p.glow());
                        stroke(out, p, path, radius, ang, y - 0.0005f, w * (1f + 2f * p.glow()), a * 0.28f * p.glow());
                    }
                    stroke(out, p, path, radius, ang, y, w, a);
                }
            }
        }
        if (p.lines() > 0) lines(out, p, prog, r0, rot + spinAngle(p, t, 0), y + 0.002f, seed);
        if (p.shape() == Shape.BLOCKS) blocks(out, p, prog, max, y, seed);
        if (p.sparkles() > 0) sparkles(out, p, t, prog, p.reach(), y, seed, view);
        return out.n;
    }

    /** A line as a band of width {@code w}; each piece a quad slightly longer so corners close. */
    private static void stroke(Sink out, Params p, Path path, float radius, float rot, float y, float w, float a) {
        float cos = (float) Math.cos(rot), sin = (float) Math.sin(rot);
        float[][] pts = path.pts();
        boolean round = pts.length > 12;
        int segs = path.closed() ? pts.length : pts.length - 1;
        for (int k = 0; k < segs; k++) {
            float[] u0 = pts[k], u1 = pts[(k + 1) % pts.length];
            float ax = (u0[0] * cos - u0[1] * sin) * radius, az = (u0[0] * sin + u0[1] * cos) * radius;
            float bx = (u1[0] * cos - u1[1] * sin) * radius, bz = (u1[0] * sin + u1[1] * cos) * radius;
            float dx = bx - ax, dz = bz - az, len = (float) Math.hypot(dx, dz);
            if (len < 1e-5f) continue;
            dx /= len;
            dz /= len;
            float ext = round ? w * 0.1f : w * 0.5f;
            ax -= dx * ext; az -= dz * ext; bx += dx * ext; bz += dz * ext;
            float nx = -dz * w / 2, nz = dx * w / 2;
            int ca = colour(p, around(ax, az, rot), a), cb = colour(p, around(bx, bz, rot), a);
            out.quad(new float[]{ax - nx, y, az - nz, ax + nx, y, az + nz, bx + nx, y, bz + nz, bx - nx, y, bz - nz}, ca, ca, cb, cb);
        }
    }

    /** Where a point is around the symbol, 0..1 and back (no seam), for the gradient. */
    private static float around(float x, float z, float rot) {
        double ang = Math.atan2(z, x) - rot;
        return (float) (0.5 - 0.5 * Math.cos(ang));
    }

    /** The circle's soft inside: a faint disc, brighter towards its rim. */
    private static void disc(Sink out, Params p, float[][] unit, float radius, float y, float a) {
        int centre = colour(p, 0f, a * 0.10f), rim = colour(p, 1f, a * 0.32f);
        for (int k = 0; k < unit.length; k++) {
            float[] u0 = unit[k], u1 = unit[(k + 1) % unit.length];
            out.quad(new float[]{0, y, 0, u0[0] * radius, y, u0[1] * radius, u1[0] * radius, y, u1[1] * radius, 0, y, 0}, centre, rim, rim, centre);
        }
    }

    // ---- the ground wave ----------------------------------------------------------------------------------

    /** Flat block tops within {@code range}, for the preview (and when the ground could not be read). */
    public static float[][] flatTiles(float range) {
        int r = (int) Math.ceil(range);
        List<float[]> out = new ArrayList<>();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                if (x * x + z * z > (range + 0.5f) * (range + 0.5f)) continue;
                out.add(new float[]{x, 0, z, (x + z) & 1});
            }
        }
        return out.toArray(new float[0][]);
    }

    /**
     * How lit a block top is, {@code d} blocks from the landing point, when the front is at {@code front}: bright where
     * the front passes, a fainter afterglow behind it ({@code trail}), nothing ahead. Tested.
     */
    public static float tileLight(float d, float front, float band, float trail) {
        float b = Math.max(0.2f, band);
        float x = (d - front) / b;
        float edge = (float) Math.exp(-x * x * 2.5f);
        float behind = d < front ? clamp01(trail) * (1f - 0.6f * (front - d) / Math.max(front, 0.5f)) : 0f;
        return Math.max(edge, behind);
    }

    /** The tops of the blocks around light up as the front passes (a shock wave), then fade out. */
    private static void ground(Sink out, Params p, float prog, float[][] tiles, float h) {
        float front = p.waveRange() * ease(prog, p.speed()) + p.band() * 0.5f * (1f - prog);
        float life = (float) Math.pow(1f - clamp01(prog), 1.2f) * Math.min(1f, prog / 0.05f);
        float lift = Math.max(0.005f, h * 0.3f);
        for (float[] tl : tiles) {
            float d = (float) Math.hypot(tl[0], tl[2]);
            float light = tileLight(d, front, p.band(), p.trail()) * life;
            if (light < 0.02f) continue;
            if (p.tiles() == TileStyle.CHECKER && tl[3] > 0.5f) light *= 0.5f;
            float t = clamp01(d / Math.max(0.5f, p.waveRange()));
            int c = colour(p, t, light);
            float x0 = tl[0] - 0.5f, x1 = tl[0] + 0.5f, z0 = tl[2] - 0.5f, z1 = tl[2] + 0.5f, y = tl[1] + lift;
            if (p.tiles() == TileStyle.OUTLINE) {
                float w = Math.max(0.03f, Math.min(0.25f, p.thickness() * 1.5f));
                out.quad(new float[]{x0, y, z0, x0, y, z1, x0 + w, y, z1, x0 + w, y, z0}, c, c, c, c);
                out.quad(new float[]{x1 - w, y, z0, x1 - w, y, z1, x1, y, z1, x1, y, z0}, c, c, c, c);
                out.quad(new float[]{x0 + w, y, z0, x0 + w, y, z0 + w, x1 - w, y, z0 + w, x1 - w, y, z0}, c, c, c, c);
                out.quad(new float[]{x0 + w, y, z1 - w, x0 + w, y, z1, x1 - w, y, z1, x1 - w, y, z1 - w}, c, c, c, c);
                if (p.glow() > 0.01f) {
                    int g = colour(p, t, light * 0.25f * p.glow());
                    out.quad(new float[]{x0 + w, y - 0.001f, z0 + w, x0 + w, y - 0.001f, z1 - w, x1 - w, y - 0.001f, z1 - w, x1 - w, y - 0.001f, z0 + w}, g, g, g, g);
                }
            } else {
                // the whole top, a hair inside its edges; with glow, its middle a little brighter
                float in = 0.015f;
                out.quad(new float[]{x0 + in, y, z0 + in, x0 + in, y, z1 - in, x1 - in, y, z1 - in, x1 - in, y, z0 + in}, c, c, c, c);
                if (p.glow() > 0.01f) {
                    int g = colour(p, t * 0.5f, light * 0.35f * p.glow());
                    float m = 0.25f;
                    out.quad(new float[]{x0 + m, y + 0.001f, z0 + m, x0 + m, y + 0.001f, z1 - m, x1 - m, y + 0.001f, z1 - m, x1 - m, y + 0.001f, z0 + m}, g, g, g, g);
                }
            }
        }
    }

    // ---- lines, sparkles, cubes ---------------------------------------------------------------------------

    /** Straight streaks pointing outwards, thinning to a tip. */
    private static void lines(Sink out, Params p, float prog, float r0, float rot, float y, long seed) {
        int n = Math.min(32, p.lines());
        float a = fade(prog) * 0.85f;
        float w = Math.max(0.01f, p.thickness() * 0.8f);
        for (int k = 0; k < n; k++) {
            float jitter = (rand(seed, 31 + k) - 0.5f) * 0.25f * (float) (Math.PI * 2 / Math.max(n, 1));
            float ang = rot + (float) (Math.PI * 2 * k / n) + jitter;
            float cx = (float) Math.cos(ang), cz = (float) Math.sin(ang);
            float len = 0.75f + 0.5f * rand(seed, 97 + k);
            float in = r0 * (0.45f + 0.35f * prog), outR = r0 * (1.0f + 0.35f * len);
            float nx = -cz * w / 2, nz = cx * w / 2;
            int ci = colour(p, 0f, a), co = colour(p, 1f, 0f); // fades to its tip
            out.quad(new float[]{cx * in - nx, y, cz * in - nz, cx * in + nx, y, cz * in + nz,
                    cx * outR + nx * 0.15f, y, cz * outR + nz * 0.15f, cx * outR - nx * 0.15f, y, cz * outR - nz * 0.15f}, ci, ci, co, co);
        }
    }

    /** Four-pointed glints that rise a little and twinkle, always facing the viewer. */
    private static void sparkles(Sink out, Params p, float t, float prog, float max, float y, long seed, float[] view) {
        int n = Math.min(24, p.sparkles());
        float[] right = cross(view, new float[]{0, 1, 0});
        if (len(right) < 1e-3f) right = new float[]{1, 0, 0};
        normalize(right);
        float[] up = cross(right, view);
        normalize(up);
        for (int i = 0; i < n; i++) {
            float delay = rand(seed, 211 + i) * 0.35f;
            float q = (prog - delay) / (1f - delay);
            if (q <= 0f || q >= 1f) continue;
            float ang = rand(seed, 307 + i) * (float) (Math.PI * 2);
            float dist = max * (0.35f + 0.7f * rand(seed, 401 + i)) * (0.65f + 0.35f * q);
            float cx = (float) Math.cos(ang) * dist, cz = (float) Math.sin(ang) * dist;
            float cy = y + 0.06f + 0.55f * q * (0.6f + 0.4f * rand(seed, 503 + i));
            float s = 0.11f * (0.6f + 0.6f * rand(seed, 601 + i)) * Math.min(1.4f, p.intensity()) * (1f - 0.4f * q);
            float tw = 0.65f + 0.35f * (float) Math.sin(t * 18f + i * 2.1f);
            int core = colour(p, rand(seed, 701 + i), fade(q) * tw), tip = core & 0x00FFFFFF;
            float th = s * 0.16f;
            out.quad(new float[]{cx - right[0] * s, cy - right[1] * s, cz - right[2] * s,
                    cx + up[0] * th, cy + up[1] * th, cz + up[2] * th,
                    cx + right[0] * s, cy + right[1] * s, cz + right[2] * s,
                    cx - up[0] * th, cy - up[1] * th, cz - up[2] * th}, tip, core, tip, core);
            out.quad(new float[]{cx - up[0] * s, cy - up[1] * s, cz - up[2] * s,
                    cx + right[0] * th, cy + right[1] * th, cz + right[2] * th,
                    cx + up[0] * s, cy + up[1] * s, cz + up[2] * s,
                    cx - right[0] * th, cy - right[1] * th, cz - right[2] * th}, tip, core, tip, core);
        }
    }

    /** Small cubes thrown outwards in an arc, shrinking and fading; lit from above. */
    private static void blocks(Sink out, Params p, float prog, float max, float y, long seed) {
        int n = Math.max(1, Math.min(24, p.blocks()));
        float a = fade(prog);
        for (int j = 0; j < n; j++) {
            float ang = (float) (Math.PI * 2 * j / n) + (rand(seed, 811 + j) - 0.5f) * 0.6f;
            float reach = max * (0.6f + 0.4f * rand(seed, 907 + j)) * ease(prog, p.speed());
            float lift = 0.35f * (0.7f + 0.6f * rand(seed, 1009 + j));
            float s = 0.16f * (0.7f + 0.5f * rand(seed, 1103 + j)) * Math.min(1.4f, p.intensity()) * (1f - 0.6f * prog);
            float cx = (float) Math.cos(ang) * reach, cz = (float) Math.sin(ang) * reach;
            float cy = y + s / 2 + 4f * lift * prog * (1f - prog);
            float yaw = ang + prog * 3f;
            cube(out, cx, cy, cz, s / 2, yaw, colour(p, rand(seed, 1201 + j), a));
        }
    }

    private static void cube(Sink out, float cx, float cy, float cz, float h, float yaw, int argb) {
        float c = (float) Math.cos(yaw) * h, s = (float) Math.sin(yaw) * h;
        float[][] ring = {{c - s, s + c}, {-c - s, -s + c}, {-c + s, -s - c}, {c + s, s - c}};
        float yb = cy - h, yt = cy + h;
        int top = argb, side = shade(argb, 0.78f), bottom = shade(argb, 0.55f);
        out.quad(new float[]{cx + ring[0][0], yt, cz + ring[0][1], cx + ring[1][0], yt, cz + ring[1][1],
                cx + ring[2][0], yt, cz + ring[2][1], cx + ring[3][0], yt, cz + ring[3][1]}, top, top, top, top);
        out.quad(new float[]{cx + ring[3][0], yb, cz + ring[3][1], cx + ring[2][0], yb, cz + ring[2][1],
                cx + ring[1][0], yb, cz + ring[1][1], cx + ring[0][0], yb, cz + ring[0][1]}, bottom, bottom, bottom, bottom);
        for (int k = 0; k < 4; k++) {
            float[] u = ring[k], v = ring[(k + 1) % 4];
            out.quad(new float[]{cx + u[0], yb, cz + u[1], cx + v[0], yb, cz + v[1], cx + v[0], yt, cz + v[1], cx + u[0], yt, cz + u[1]},
                    side, side, side, side);
        }
    }

    private static int shade(int argb, float k) {
        int r = Math.round(((argb >> 16) & 0xFF) * k), g = Math.round(((argb >> 8) & 0xFF) * k), b = Math.round((argb & 0xFF) * k);
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    // ---- small maths ----------------------------------------------------------------------------------------

    /** A repeatable random number 0..1 for (seed, salt). */
    static float rand(long seed, int salt) {
        long z = seed + salt * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 40) / (float) (1L << 24);
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static float len(float[] v) { return (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); }

    private static void normalize(float[] v) {
        float l = len(v);
        if (l < 1e-6f) return;
        v[0] /= l;
        v[1] /= l;
        v[2] /= l;
    }
}

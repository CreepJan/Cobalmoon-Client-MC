/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.target;

import dev.cobalmoon.core.landing.LandingGeometry;

/**
 * The geometry of Target Effects' six styles, as coloured quads (the same {@link LandingGeometry.Sink} the world and the
 * menu preview use). Everything is built from soft pieces so nothing looks pixelated: ribbons with a solid core, edges
 * that fade to nothing and an optional faint halo; discs and stars that glow out from their centre. Coordinates are
 * camera-relative, so "towards the camera" at a point P is simply -P.
 *
 * <p>No allocation while drawing: one builder owns its scratch buffers and is reused every frame. Every count is
 * capped (see {@link Quality}). Tested.
 */
public final class TargetFx {
    public enum Style { ORBIT, PRISM, WAVES, COMET, CROWN, SCAN }

    /** Detail: fewer segments and no halo at LOW; the logic is the same at every level. */
    public enum Quality {
        LOW(24, 6, 12, false), MEDIUM(40, 10, 24, true), HIGH(64, 14, 48, true);

        public final int arc, disc, comet;
        public final boolean halo;

        Quality(int arc, int disc, int comet, boolean halo) {
            this.arc = arc;
            this.disc = disc;
            this.comet = comet;
            this.halo = halo;
        }
    }

    public enum PrismShape { DIAMOND, TRIANGLE, BRACKET }

    public enum WaveShape { CIRCLE, HEXAGON, SQUARE }

    public enum CrownSymbol { DOTS, STARS, DIAMONDS }

    public enum ScanShape { LINE, RING }

    public enum ScanDirection { UP, DOWN }

    /** Every setting, as plain values (rebuilt only when a setting changes). */
    public record Params(Style style, int color, int color2, float opacity, float glow, float scale, float gap, float speed,
                         boolean still, Quality quality,
                         float orbitTilt, int orbitNodes, float orbitPulse,
                         PrismShape prismShape, float prismSize, float prismThickness, float prismEntry, boolean prismStill,
                         WaveShape waveShape, float waveRadius, int waveCount, float waveInterval, float waveDuration, boolean waveRepeat,
                         float cometLength, float cometWidth, int cometSegments, float cometFade, float cometFollow,
                         CrownSymbol crownSymbol, float crownSize, int crownCount,
                         ScanShape scanShape, ScanDirection scanDirection, float scanThickness, float scanDuration,
                         boolean scanRepeat, float scanInterval) {}

    /** Hard limit of comet points per tail, whatever the settings say. */
    public static final int COMET_CAP = 48;

    /**
     * One target being drawn: where (feet, camera-relative), its size, how long since it was acquired, how visible it
     * is now, whether it is going away, and its two comet tails (world positions, newest last).
     */
    public static final class Target {
        public float x, y, z, width = 0.6f, height = 1.8f;
        public float age, fade;
        public boolean leaving;
        // comet: two tails, ring buffers of world positions and their times
        final double[][] tail = {new double[COMET_CAP * 3], new double[COMET_CAP * 3]};
        final double[] times = new double[COMET_CAP];
        int head, count;
        final double[][] anchor = new double[2][3];
        boolean anchored;
        double lastSample = -1;

        /** Forgets everything (a new target, a new style, the world closed). */
        public void reset() {
            age = 0;
            fade = 0;
            leaving = false;
            head = 0;
            count = 0;
            anchored = false;
            lastSample = -1;
        }
    }

    // scratch, reused for every ribbon / quad
    private final float[] q = new float[12];
    private final float[] pts = new float[3 * 130];
    private final int[] cols = new int[130];
    private final float[] wid = new float[130];
    private final float[] side = new float[3 * 130];
    private final float[] styleBasis = new float[6], dotBasis = new float[6], sideA = new float[3], sideB = new float[3];
    private int quads;

    /**
     * Draws one target. {@code time} is a steady clock in seconds (for the continuous motion); {@code cx,cy,cz} is the
     * camera's world position (only for the comet, which keeps world positions). Returns the number of quads.
     */
    public int draw(Params p, Target t, double time, double cx, double cy, double cz, LandingGeometry.Sink out) {
        quads = 0;
        if (t.fade <= 0.002f) return 0;
        float motion = p.still() ? 0f : p.speed();
        float clock = (float) (time % 3600.0) * motion;
        switch (p.style()) {
            case ORBIT -> orbit(p, t, clock, out);
            case PRISM -> prism(p, t, clock, out);
            case WAVES -> waves(p, t, out);
            case COMET -> comet(p, t, time, cx, cy, cz, out);
            case CROWN -> crown(p, t, clock, out);
            case SCAN -> scan(p, t, out);
        }
        return quads;
    }

    // ------------------------------------------------------------------------------------------------ styles

    /** A cobalt crescent around the body, breathing; small glowing nodes on slow tilted orbits. */
    private void orbit(Params p, Target t, float clock, LandingGeometry.Sink out) {
        float cxr = t.x, cyr = t.y + t.height * 0.55f, czr = t.z;
        float r = (t.width * 0.5f + 0.28f + p.gap()) * p.scale();
        float tilt = (float) Math.toRadians(p.orbitTilt());
        float breathe = 1f - p.orbitPulse() * 0.4f * (0.5f + 0.5f * (float) Math.sin(clock * 2.2f));
        float a = p.opacity() * t.fade * breathe;
        float start = clock * 0.35f;
        int n = Math.min(p.quality().arc, 120) * 2 / 3;
        float span = (float) Math.toRadians(230);
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            double th = start + span * u;
            ringPoint(pts, i, cxr, cyr, czr, r, th, tilt, 0f);
            float shape = (float) Math.pow(Math.sin(Math.PI * u), 0.8); // crescent: full in the middle, fine at the tips
            wid[i] = 0.022f * p.scale() * (0.25f + 0.75f * shape);
            cols[i] = alpha(p.color(), a * (0.35f + 0.65f * shape));
        }
        ribbon(p, n + 1, false, false, out);
        int nodes = Math.max(1, Math.min(3, p.orbitNodes()));
        for (int k = 0; k < nodes; k++) {
            float tk = tilt * (k % 2 == 0 ? 1f : -1f) * (0.7f + 0.3f * k);
            double th = Math.PI * 2 * k / nodes + clock * (0.9f + 0.3f * k);
            float rk = r * (0.95f + 0.08f * k);
            float hk = (k - (nodes - 1) / 2f) * t.height * 0.16f;
            ringPoint(pts, 0, cxr, cyr + hk, czr, rk, th, tk, 0f);
            glowDot(p, pts[0], pts[1], pts[2], 0.045f * p.scale(), p.color2(), a, out);
        }
    }

    /** Small translucent pieces at the corners of the space the target fills; they slide into focus, then hang still. */
    private void prism(Params p, Target t, float clock, LandingGeometry.Sink out) {
        float in = easeOut(Math.min(1f, t.age * 2.5f * p.prismEntry()));
        float drift = (1f - in) * 0.35f + (t.leaving ? (1f - t.fade) * 0.25f : 0f);
        float a = p.opacity() * t.fade * in;
        float ccx = t.x, ccy = t.y + t.height * 0.5f, ccz = t.z;
        // the camera-facing plane through the body's centre
        float[] b = basis(styleBasis, ccx, ccy, ccz);
        float hw = t.width * 0.5f + 0.1f + p.gap() * 0.6f + drift, hh = t.height * 0.5f + 0.06f + p.gap() * 0.4f + drift;
        float s = p.prismSize() * p.scale();
        for (int k = 0; k < 4; k++) {
            float sx = (k == 0 || k == 3) ? -1f : 1f, sy = k < 2 ? 1f : -1f;
            float bob = p.prismStill() ? 0f : (float) Math.sin(clock * 1.6f + k * 1.3f) * 0.012f;
            // the lower pieces stay above the feet (the ground would hide them), the upper ones above the head
            float lowY = -(t.height * 0.5f - 0.18f) + drift * 0.3f;
            float px = sx * hw, py = (sy > 0 ? hh : lowY) + bob;
            switch (p.prismShape()) {
                case DIAMOND -> {
                    planar(b, ccx, ccy, ccz, 0, px, py + s);
                    planar(b, ccx, ccy, ccz, 1, px + s * 0.75f, py);
                    planar(b, ccx, ccy, ccz, 2, px, py - s);
                    planar(b, ccx, ccy, ccz, 3, px - s * 0.75f, py);
                    outline(p, 4, true, a, out);
                    fan(p, ccx, ccy, ccz, b, px, py, 4, a * 0.22f, out);
                }
                case TRIANGLE -> { // pointing at the body
                    float ix = -sx * s * 0.9f, iy = -sy * s * 0.9f;
                    planar(b, ccx, ccy, ccz, 0, px + ix, py + iy);
                    planar(b, ccx, ccy, ccz, 1, px + sx * s * 0.35f - sy * s * 0.6f, py + sy * s * 0.35f + sx * s * 0.6f);
                    planar(b, ccx, ccy, ccz, 2, px + sx * s * 0.35f + sy * s * 0.6f, py + sy * s * 0.35f - sx * s * 0.6f);
                    outline(p, 3, true, a, out);
                    fan(p, ccx, ccy, ccz, b, px + ix * 0.2f, py + iy * 0.2f, 3, a * 0.22f, out);
                }
                case BRACKET -> { // a corner mark: two short arms
                    planar(b, ccx, ccy, ccz, 0, px - sx * s * 1.6f, py);
                    planar(b, ccx, ccy, ccz, 1, px, py);
                    planar(b, ccx, ccy, ccz, 2, px, py - sy * s * 1.6f);
                    outline(p, 3, false, a, out);
                }
            }
        }
    }

    /** Thin rings (or hexagons, squares) on the ground at the feet, growing and fading. */
    private void waves(Params p, Target t, LandingGeometry.Sink out) {
        int maxWaves = Math.max(1, Math.min(5, p.waveCount()));
        float dur = Math.max(0.2f, p.waveDuration()), every = Math.max(0.15f, p.waveInterval());
        float age = t.age * Math.max(0.2f, p.speed());
        int last = p.waveRepeat() && !p.still() ? (int) Math.floor(age / every) : 0;
        int drawn = 0;
        for (int k = last; k >= 0 && drawn < maxWaves; k--) {
            float since = age - k * every;
            if (since < 0) continue;
            float prog = since / dur;
            if (prog >= 1f) break; // older ones are gone too
            drawn++;
            float e = easeOut(prog);
            float r = (t.width * 0.35f + (p.waveRadius() * p.scale() - t.width * 0.35f) * e);
            float a = p.opacity() * t.fade * (float) Math.pow(1f - prog, 1.4);
            int n = switch (p.waveShape()) {
                case CIRCLE -> Math.min(p.quality().arc, 120);
                case HEXAGON -> 6;
                case SQUARE -> 4;
            };
            float rot = p.waveShape() == WaveShape.SQUARE ? (float) (Math.PI / 4) : (float) (Math.PI / 6);
            for (int i = 0; i < n; i++) {
                double th = rot + Math.PI * 2 * i / n;
                pts[i * 3] = t.x + (float) Math.cos(th) * r;
                pts[i * 3 + 1] = t.y + 0.02f + 0.004f * k; // just above the ground, each wave on its own layer
                pts[i * 3 + 2] = t.z + (float) Math.sin(th) * r;
                wid[i] = 0.018f * p.scale() * (1f - 0.5f * prog);
                cols[i] = alpha(Mix.lerp(p.color(), p.color2(), prog), a);
            }
            ribbon(p, n, true, true, out);
        }
    }

    /** Two short curved tails of light following the target, lagging and fading. */
    private void comet(Params p, Target t, double time, double cx, double cy, double cz, LandingGeometry.Sink out) {
        int cap = Math.max(4, Math.min(Math.min(COMET_CAP, p.quality().comet), p.cometSegments()));
        double length = Math.max(0.05, p.cometLength());
        // the points still alive, newest first; spread evenly when there are more than the cap
        int alive = 0;
        while (alive < t.count && time - t.times[Math.floorMod(t.head - 1 - alive, COMET_CAP)] <= length) alive++;
        int stride = Math.max(1, (alive + cap - 1) / cap);
        for (int k = 0; k < 2; k++) {
            int n = 0;
            for (int j = 0; j < alive && n < cap; j += stride) {
                int idx = Math.floorMod(t.head - 1 - j, COMET_CAP);
                double ageS = time - t.times[idx];
                float life = (float) (1.0 - ageS / length); // 1 = newest
                pts[n * 3] = (float) (t.tail[k][idx * 3] - cx);
                pts[n * 3 + 1] = (float) (t.tail[k][idx * 3 + 1] - cy);
                pts[n * 3 + 2] = (float) (t.tail[k][idx * 3 + 2] - cz);
                float fadeLife = (float) Math.pow(life, Math.max(0.3f, p.cometFade()));
                wid[n] = p.cometWidth() * p.scale() * (0.15f + 0.85f * life);
                cols[n] = alpha(Mix.lerp(p.color2(), p.color(), life), p.opacity() * t.fade * fadeLife);
                n++;
            }
            if (n >= 2) ribbon(p, n, false, false, out);
        }
    }

    /**
     * Records the comet tails' heads for this frame: two points circling the body a little, following the target with
     * the chosen strength. World coordinates. Call once per frame before drawing.
     */
    public static void sampleComet(Params p, Target t, double time, double fx, double fy, double fz) {
        double spin = time * 2.4 * (p.still() ? 0 : p.speed());
        double r = (t.width * 0.5 + 0.18 + p.gap() * 0.6) * p.scale();
        double follow = Math.max(0.02, Math.min(1.0, p.cometFollow()));
        for (int k = 0; k < 2; k++) {
            double a = spin + Math.PI * k;
            double tx = fx + Math.cos(a) * r, ty = fy + t.height * (k == 0 ? 0.68 : 0.32) + Math.sin(spin * 0.7 + k) * 0.08, tz = fz + Math.sin(a) * r;
            double[] h = t.anchor[k];
            if (!t.anchored) {
                h[0] = tx;
                h[1] = ty;
                h[2] = tz;
            } else {
                h[0] += (tx - h[0]) * follow;
                h[1] += (ty - h[1]) * follow;
                h[2] += (tz - h[2]) * follow;
            }
        }
        t.anchored = true;
        if (t.lastSample >= 0 && time - t.lastSample < 1 / 90.0) return; // at most 90 points a second
        t.lastSample = time;
        int i = t.head;
        for (int k = 0; k < 2; k++) System.arraycopy(t.anchor[k], 0, t.tail[k], i * 3, 3);
        t.times[i] = time;
        t.head = (i + 1) % COMET_CAP;
        t.count = Math.min(COMET_CAP, t.count + 1);
    }

    /** A small arc above the head, with a few stars or points travelling slowly along it. */
    private void crown(Params p, Target t, float clock, LandingGeometry.Sink out) {
        float a = p.opacity() * t.fade;
        float r = Math.max(0.2f, t.width * 0.48f) * p.scale();
        float hy = t.y + t.height + 0.08f + p.gap() * 0.5f;
        float tilt = (float) Math.toRadians(12);
        // the open side faces away from the camera, so the arc frames the head from the front
        double away = Math.atan2(-t.z, -t.x) + Math.PI;
        float span = (float) Math.toRadians(250);
        double start = away - span / 2 + Math.PI;
        int n = Math.min(p.quality().arc, 120) / 2;
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            ringPoint(pts, i, t.x, hy, t.z, r, start + span * u, tilt, 0f);
            float shape = (float) Math.sin(Math.PI * u);
            wid[i] = 0.012f * p.scale() * (0.4f + 0.6f * shape);
            cols[i] = alpha(p.color(), a * (0.25f + 0.75f * shape));
        }
        ribbon(p, n + 1, false, false, out);
        int count = Math.max(1, Math.min(6, p.crownCount()));
        float size = p.crownSize() * p.scale();
        for (int k = 0; k < count; k++) {
            float u = (float) (((clock * 0.08) + k / (double) count) % 1.0);
            float vis = (float) Math.sin(Math.PI * u); // appear and leave softly at the ends
            ringPoint(pts, 0, t.x, hy, t.z, r, start + span * u, tilt, 0f);
            float x = pts[0], y = pts[1] + size * 0.6f, z = pts[2];
            switch (p.crownSymbol()) {
                case DOTS -> glowDot(p, x, y, z, size * 0.55f, p.color2(), a * vis, out);
                case STARS -> star(p, x, y, z, size, 4, p.color2(), a * vis, clock * 0.6f + k, out);
                case DIAMONDS -> star(p, x, y, z, size * 0.8f, 2, p.color2(), a * vis, 0f, out);
            }
        }
    }

    /** On acquiring (and, if chosen, every few seconds) a thin line of light sweeps over the body once. */
    private void scan(Params p, Target t, LandingGeometry.Sink out) {
        float dur = Math.max(0.15f, p.scanDuration());
        float since = t.age * Math.max(0.2f, p.speed());
        if (p.scanRepeat() && !p.still()) since %= Math.max(dur + 0.2f, p.scanInterval());
        if (since > dur) return;
        float s = since / dur;
        float env = (float) Math.sin(Math.PI * Math.min(1f, s)); // in and out smoothly
        float level = p.scanDirection() == ScanDirection.UP ? s : 1f - s;
        float y = t.y + t.height * level;
        float a = p.opacity() * t.fade * env;
        float th = p.scanThickness() * p.scale();
        if (p.scanShape() == ScanShape.LINE) {
            float[] b = basis(styleBasis, t.x, y, t.z);
            float hw = t.width * 0.5f + 0.12f + p.gap() * 0.5f;
            int n = 12;
            for (int i = 0; i <= n; i++) {
                float u = i / (float) n;
                planar(b, t.x, y, t.z, i, -hw + 2 * hw * u, 0);
                wid[i] = th * 0.5f;
                cols[i] = alpha(p.color(), a * (float) Math.pow(Math.sin(Math.PI * u), 0.5));
            }
            ribbon(p, n + 1, false, false, out);
            // the light it leaves behind: a soft band fading towards where it came from
            float back = (p.scanDirection() == ScanDirection.UP ? -1 : 1) * t.height * 0.18f;
            float band = a * 0.28f * (0.4f + p.glow());
            for (int i = 0; i < n; i++) { // soft towards the sides too, like the line
                float u0 = i / (float) n, u1 = (i + 1) / (float) n;
                int c0 = alpha(p.color2(), band * (float) Math.pow(Math.sin(Math.PI * u0), 0.7));
                int c1 = alpha(p.color2(), band * (float) Math.pow(Math.sin(Math.PI * u1), 0.7));
                float x0 = t.x + b[0] * (-hw + 2 * hw * u0), z0 = t.z + b[2] * (-hw + 2 * hw * u0);
                float x1 = t.x + b[0] * (-hw + 2 * hw * u1), z1 = t.z + b[2] * (-hw + 2 * hw * u1);
                quad(out, x0, y, z0, x1, y, z1, x1, y + back, z1, x0, y + back, z0, c0, c1, c1 & 0x00FFFFFF, c0 & 0x00FFFFFF);
            }
        } else {
            float r = (t.width * 0.5f + 0.1f + p.gap() * 0.4f) * p.scale();
            int n = Math.min(p.quality().arc, 120);
            for (int i = 0; i < n; i++) {
                double ang = Math.PI * 2 * i / n;
                pts[i * 3] = t.x + (float) Math.cos(ang) * r;
                pts[i * 3 + 1] = y;
                pts[i * 3 + 2] = t.z + (float) Math.sin(ang) * r;
                wid[i] = th * 0.5f;
                cols[i] = alpha(p.color(), a);
            }
            ribbon(p, n, true, true, out);
        }
    }

    // ------------------------------------------------------------------------------------------------ pieces

    /** A point of a circle (radius r around c), tilted by {@code tilt} around the x axis. */
    private static void ringPoint(float[] dst, int i, float cx, float cy, float cz, float r, double th, float tilt, float lift) {
        float x = (float) Math.cos(th) * r, z = (float) Math.sin(th) * r;
        float y = z * (float) Math.sin(tilt);
        z = z * (float) Math.cos(tilt);
        dst[i * 3] = cx + x;
        dst[i * 3 + 1] = cy + y + lift;
        dst[i * 3 + 2] = cz + z;
    }

    /** right (3) and up (3) of the plane facing the camera at a point. */
    private static float[] basis(float[] dst, float px, float py, float pz) {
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

    private void planar(float[] b, float cx, float cy, float cz, int i, float u, float v) {
        pts[i * 3] = cx + b[0] * u + b[3] * v;
        pts[i * 3 + 1] = cy + b[1] * u + b[4] * v;
        pts[i * 3 + 2] = cz + b[2] * u + b[5] * v;
    }

    /** The points in {@code pts} as a fine outline of the prism thickness. */
    private void outline(Params p, int n, boolean closed, float a, LandingGeometry.Sink out) {
        for (int i = 0; i < n; i++) {
            wid[i] = p.prismThickness() * p.scale() * 0.5f;
            cols[i] = alpha(p.color(), a);
        }
        ribbon(p, n, closed, false, out);
    }

    /** A translucent fill from a centre (in the plane) to the points in {@code pts}. */
    private void fan(Params p, float cx, float cy, float cz, float[] b, float u, float v, int n, float a, LandingGeometry.Sink out) {
        float ox = cx + b[0] * u + b[3] * v, oy = cy + b[1] * u + b[4] * v, oz = cz + b[2] * u + b[5] * v;
        int c = alpha(p.color2(), a), rim = alpha(p.color2(), a * 0.5f);
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            quad(out, ox, oy, oz, ox, oy, oz, pts[j * 3], pts[j * 3 + 1], pts[j * 3 + 2], pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2], c, c, rim, rim);
        }
    }

    /** A glowing disc facing the camera: bright centre, soft edge, faint halo. */
    private void glowDot(Params p, float x, float y, float z, float r, int color, float a, LandingGeometry.Sink out) {
        if (a <= 0.004f) return;
        float[] b = basis(dotBasis, x, y, z);
        int segs = p.quality().disc;
        int core = alpha(Mix.lerp(color, 0xFFFFFFFF, 0.55f), a), rim = alpha(color, a * 0.8f), edge = rim & 0x00FFFFFF;
        float halo = r * (1.6f + 2.4f * p.glow());
        int haloIn = alpha(color, a * 0.35f * p.glow());
        for (int i = 0; i < segs; i++) {
            double t0 = Math.PI * 2 * i / segs, t1 = Math.PI * 2 * (i + 1) / segs;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0), c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            float ax = x + (b[0] * c0 + b[3] * s0) * r, ay = y + (b[1] * c0 + b[4] * s0) * r, az = z + (b[2] * c0 + b[5] * s0) * r;
            float bx = x + (b[0] * c1 + b[3] * s1) * r, by = y + (b[1] * c1 + b[4] * s1) * r, bz = z + (b[2] * c1 + b[5] * s1) * r;
            quad(out, x, y, z, x, y, z, bx, by, bz, ax, ay, az, core, core, rim, rim);
            float sr = r * 1.35f; // soft edge
            quad(out, ax, ay, az, bx, by, bz, x + (b[0] * c1 + b[3] * s1) * sr, y + (b[1] * c1 + b[4] * s1) * sr, z + (b[2] * c1 + b[5] * s1) * sr,
                    x + (b[0] * c0 + b[3] * s0) * sr, y + (b[1] * c0 + b[4] * s0) * sr, z + (b[2] * c0 + b[5] * s0) * sr, rim, rim, edge, edge);
            if (p.quality().halo && p.glow() > 0.01f) {
                quad(out, ax, ay, az, bx, by, bz, x + (b[0] * c1 + b[3] * s1) * halo, y + (b[1] * c1 + b[4] * s1) * halo, z + (b[2] * c1 + b[5] * s1) * halo,
                        x + (b[0] * c0 + b[3] * s0) * halo, y + (b[1] * c0 + b[4] * s0) * halo, z + (b[2] * c0 + b[5] * s0) * halo,
                        haloIn, haloIn, haloIn & 0x00FFFFFF, haloIn & 0x00FFFFFF);
            }
        }
    }

    /** A soft star facing the camera: {@code points} long rays (2 = a diamond) with a glow at the centre. */
    private void star(Params p, float x, float y, float z, float r, int points, int color, float a, float spin, LandingGeometry.Sink out) {
        if (a <= 0.004f) return;
        float[] b = basis(dotBasis, x, y, z);
        int core = alpha(Mix.lerp(color, 0xFFFFFFFF, 0.6f), a), tip = alpha(color, a * 0.25f);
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
        glowDot(p, x, y, z, r * 0.22f, color, a * 0.8f, out);
    }

    /**
     * A ribbon along the points in {@code pts} (widths in {@code wid}, colours in {@code cols}): a solid core, soft
     * edges that fade out, and a faint halo when glow is on. It faces the camera, or lies flat (ground waves). Corners
     * are mitred so polygons keep an even width.
     */
    private void ribbon(Params p, int n, boolean closed, boolean flat, LandingGeometry.Sink out) {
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
        boolean halo = p.quality().halo && p.glow() > 0.01f;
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
            if (halo) {
                float h0 = w0 + f0 + w0 * 4f * p.glow(), h1 = w1 + f1 + w1 * 4f * p.glow();
                int g0 = scaleAlpha(c0, 0.3f * p.glow()), g1 = scaleAlpha(c1, 0.3f * p.glow());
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

    private void quad(LandingGeometry.Sink out, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2,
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
    static int alpha(int argb, float a) {
        float k = Math.max(0f, Math.min(1f, a)) * ((argb >>> 24) / 255f);
        return (Math.round(k * 255) << 24) | (argb & 0xFFFFFF);
    }

    static int scaleAlpha(int argb, float k) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, k)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    static float easeOut(float x) {
        float t = Math.max(0f, Math.min(1f, x));
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    /** Colour mixing. */
    static final class Mix {
        static int lerp(int a, int b, float t) {
            t = Math.max(0f, Math.min(1f, t));
            int out = 0;
            for (int sh = 0; sh <= 24; sh += 8) {
                int ca = (a >>> sh) & 0xFF, cb = (b >>> sh) & 0xFF;
                out |= Math.round(ca + (cb - ca) * t) << sh;
            }
            return out;
        }
    }
}

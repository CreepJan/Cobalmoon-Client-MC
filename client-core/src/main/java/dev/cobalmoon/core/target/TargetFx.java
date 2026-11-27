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
public final class TargetFx extends dev.cobalmoon.core.fx.SoftBrush {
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


    /**
     * Draws one target. {@code time} is a steady clock in seconds (for the continuous motion); {@code cx,cy,cz} is the
     * camera's world position (only for the comet, which keeps world positions). Returns the number of quads.
     */
    public int draw(Params p, Target t, double time, double cx, double cy, double cz, LandingGeometry.Sink out) {
        quads = 0;
        discSegs = p.quality().disc;
        halo = p.quality().halo;
        glowAmt = p.glow();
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
        ribbon(n + 1, false, false, out);
        int nodes = Math.max(1, Math.min(3, p.orbitNodes()));
        for (int k = 0; k < nodes; k++) {
            float tk = tilt * (k % 2 == 0 ? 1f : -1f) * (0.7f + 0.3f * k);
            double th = Math.PI * 2 * k / nodes + clock * (0.9f + 0.3f * k);
            float rk = r * (0.95f + 0.08f * k);
            float hk = (k - (nodes - 1) / 2f) * t.height * 0.16f;
            ringPoint(pts, 0, cxr, cyr + hk, czr, rk, th, tk, 0f);
            glowDot(pts[0], pts[1], pts[2], 0.045f * p.scale(), p.color2(), a, out);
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
                cols[i] = alpha(lerp(p.color(), p.color2(), prog), a);
            }
            ribbon(n, true, true, out);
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
                cols[n] = alpha(lerp(p.color2(), p.color(), life), p.opacity() * t.fade * fadeLife);
                n++;
            }
            if (n >= 2) ribbon(n, false, false, out);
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
        ribbon(n + 1, false, false, out);
        int count = Math.max(1, Math.min(6, p.crownCount()));
        float size = p.crownSize() * p.scale();
        for (int k = 0; k < count; k++) {
            float u = (float) (((clock * 0.08) + k / (double) count) % 1.0);
            float vis = (float) Math.sin(Math.PI * u); // appear and leave softly at the ends
            ringPoint(pts, 0, t.x, hy, t.z, r, start + span * u, tilt, 0f);
            float x = pts[0], y = pts[1] + size * 0.6f, z = pts[2];
            switch (p.crownSymbol()) {
                case DOTS -> glowDot(x, y, z, size * 0.55f, p.color2(), a * vis, out);
                case STARS -> star(x, y, z, size, 4, p.color2(), a * vis, clock * 0.6f + k, out);
                case DIAMONDS -> star(x, y, z, size * 0.8f, 2, p.color2(), a * vis, 0f, out);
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
            ribbon(n + 1, false, false, out);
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
            ribbon(n, true, true, out);
        }
    }

    // ------------------------------------------------------------------------------------------------ pieces

    /** The points in {@code pts} as a fine outline of the prism thickness. */
    private void outline(Params p, int n, boolean closed, float a, LandingGeometry.Sink out) {
        for (int i = 0; i < n; i++) {
            wid[i] = p.prismThickness() * p.scale() * 0.5f;
            cols[i] = alpha(p.color(), a);
        }
        ribbon(n, closed, false, out);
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

}

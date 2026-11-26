/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Decides, each frame, which sky layers to draw and where. Every layer is drawn by Cobalmoon's procedural sky shader
 * ({@code cobalmoon:core/sky_procedural}): the sky-wide layers (stars, energy webs, plasma, nebulae, aurora, haze) are
 * computed per pixel from the direction you look at, on a sphere around the camera, so they are sharp at any
 * resolution, never repeat and have no seam or pinch; the moon, rings, halos, sparks and meteors are drawn the same way
 * on small quads. Per frame only a matrix and a few numbers change per layer: nothing is rebuilt or uploaded.
 *
 * <p>Everything is multiplied by how much the custom sky shows now ({@link Atmosphere#shown()}: always, at night or
 * between two hours, with smooth fades), by the opacity and by the rain, so nothing ever switches abruptly. The light
 * is added onto the sky like the sun's, so the layers only brighten it.
 */
public final class SkyPainter {
    /** Draws the custom layers; each Minecraft version supplies one. */
    public interface Canvas {
        /**
         * One procedural layer: a static mesh, its model matrix (camera-relative), the primary colour (rgb) with the
         * layer's strength (a), and 16 parameters ({@link #params}).
         */
        void drawSky(SkyMesh mesh, Matrix4f model, float[] colour, float[] params);
    }

    /** What the shader draws (the same numbers as in the shader). */
    static final int STARS = 0, WEB = 1, PLASMA = 2, NEBULA = 3, AURORA = 4, HAZE = 5,
            MOON = 10, RING = 11, GLOW = 12, SPARK = 13, STREAK = 14, CORONA = 15;

    private static final float DIST = 100f; // like vanilla's sun and moon
    private static final long START = System.nanoTime();
    /** Most sparks drawn at once (each is one small draw). */
    static final int MAX_SPARKS = 40;

    private SkyPainter() {}

    /** True when there is anything to draw in this dimension (cheap; lets mixins skip all work). */
    public static boolean wantsLayers(AtmosphereState.Dim dim) {
        SkyConfig c = Atmosphere.active();
        if (c == null || c.isVanilla() || dim == AtmosphereState.Dim.NETHER || Atmosphere.pausedByShaders()) return false;
        if (Atmosphere.shown() <= 0.002f) return false;
        return c.stars || c.nebula || c.aurora || c.corona || c.filaments || c.particles || c.meteors || c.haze || c.halo
                || (c.moon && c.base().featuredMoon());
    }

    /** Every mesh the sky draws (so a renderer can upload them before its sky pass). */
    public static List<SkyMesh> meshes() {
        return new ArrayList<>(List.of(SkyMesh.quad(), sphere(Atmosphere.quality())));
    }

    /** The sky sphere: rounder at higher quality (the layers themselves are per pixel at every quality). */
    private static SkyMesh sphere(AtmosphereState.Quality q) {
        return SkyMesh.sphere(q.segments() * 2, q == AtmosphereState.Quality.LOW ? 6 : 10);
    }

    /** The 16 shader parameters: secondary colour and mode, time, brightness, density, detail, then p0..p7. Tested. */
    static float[] params(int mode, float[] secondary, float time, float brightness, float density, float detail, float... p) {
        float[] m = new float[16];
        m[0] = secondary[0];
        m[1] = secondary[1];
        m[2] = secondary[2];
        m[3] = mode;
        m[4] = time;
        m[5] = brightness;
        m[6] = density;
        m[7] = detail;
        for (int i = 0; i < Math.min(8, p.length); i++) m[8 + i] = p[i];
        return m;
    }

    private static float[] colour(float[] rgb, float strength) {
        return new float[]{rgb[0], rgb[1], rgb[2], Math.max(0f, Math.min(2f, strength))};
    }

    /** Draws the custom layers of the current dimension, after vanilla's sky. */
    public static void paint(Canvas canvas, AtmosphereState.Dim dim) {
        SkyConfig c = Atmosphere.active();
        if (c == null || c.isVanilla() || dim == AtmosphereState.Dim.NETHER || Atmosphere.pausedByShaders()) return;
        AtmosphereState st = Atmosphere.get().state();
        AtmosphereState.Quality q = st.quality;
        float detail = q == AtmosphereState.Quality.LOW ? 0f : q == AtmosphereState.Quality.BALANCED ? 1f : 2f;

        float shown = Atmosphere.shown();
        if (shown <= 0.002f) return;
        float t = st.animations ? (System.nanoTime() - START) / 1e9f * c.animationSpeed : 0f;
        float spin = c.rotation;
        Minecraft mc = Minecraft.getInstance();
        float rain = mc.level != null ? mc.level.getRainLevel(1f) : 0f;
        float vis = shown * c.opacity * (1f - 0.75f * rain);
        float k = Math.min(1.5f, c.intensity) * vis;

        // 3D depth: the layers turn very slightly against each other as you move, nearest ones more.
        double px = 0, pz = 0;
        var viewer = mc.getCameraEntity();
        if (st.depth3d && c.depth > 0f && viewer != null) {
            px = viewer.getX() * 0.00035 * c.depth;
            pz = viewer.getZ() * 0.00035 * c.depth;
        }
        SkyMesh sky = sphere(q);
        SkyPreset base = c.base();
        float[] p1 = rgb(c.primary), p2 = c.gradient ? rgb(c.secondary) : p1;
        float bright = c.glow;

        if (c.haze && base.uses(SkyPreset.Element.HAZE)) {
            float day = Math.max(0.25f, Atmosphere.daylight());
            canvas.drawSky(sky, layer(0, 0, 0), colour(p1, 0.55f * k * day), params(HAZE, p2, t, bright, 1, detail));
        }
        if (c.nebula) {
            float strength = base == SkyPreset.NEBULA ? 0.85f : base == SkyPreset.VOID_MOON ? 0.22f : 0.38f;
            float[] a = base == SkyPreset.NEBULA || base == SkyPreset.VOID_MOON ? p1 : mixRgb(p1, new float[]{0.55f, 0.62f, 1f}, 0.5f);
            float[] b = base == SkyPreset.NEBULA || base == SkyPreset.VOID_MOON ? p2 : mixRgb(p2, new float[]{0.7f, 0.5f, 1f}, 0.5f);
            canvas.drawSky(sky, layer(t * 0.004f * spin, px, pz), colour(a, strength * k * bright),
                    params(NEBULA, b, t, bright, 1, detail, 0, base == SkyPreset.NEBULA ? 1f : 0.8f));
        }
        if (c.aurora) {
            canvas.drawSky(sky, layer((float) px * 0.6f, 0, 0), colour(p1, 0.9f * k * bright), params(AURORA, p2, t, bright, 1, detail));
        }
        if (c.stars && c.starCount > 0.01f && c.starBrightness > 0.01f) {
            float twinkle = st.animations ? 1f : 0f;
            canvas.drawSky(sky, layer(t * 0.0025f * spin, px * 1.6, pz * 1.6), colour(new float[]{1, 1, 1}, vis * Math.min(1.5f, c.intensity)),
                    params(STARS, p2, t, bright, 1, detail, c.starCount, c.starSize, c.starBrightness, twinkle));
        }
        if (c.filaments && base.uses(SkyPreset.Element.FILAMENTS)) {
            int mode = base == SkyPreset.ELECTRIC_WEB ? WEB : PLASMA;
            canvas.drawSky(sky, layer(t * 0.003f * spin, px * 0.7, pz * 0.7), colour(p1, k),
                    params(mode, p2, t, bright, c.filamentDensity, detail, c.filamentBrightness));
        }
        if (c.particles && base.uses(SkyPreset.Element.PARTICLES)) sparks(canvas, c, q, t, spin, px, pz, vis, p1, p2, detail);
        if (c.meteors && base.uses(SkyPreset.Element.METEORS)) meteors(canvas, c, t, px, pz, vis, p1, detail);
        if (base.featuredMoon() && (c.moon || c.halo)) moon(canvas, c, t, px, pz, k, p1, p2, st.animations, detail);
        if (base.keepsVanillaSky() && c.halo) vanillaHalos(canvas, c, t, k, p1, p2, detail);
        if (c.corona) {
            celestial(canvas, GLOW, 15, 36, 40f * c.haloSize, px, pz, new float[]{1f, 0.72f, 0.42f}, 0.55f * k, t, detail);
            float turn = st.animations ? t * 0.02f * spin : 0f;
            Matrix4f m = direction(15, 36, px, pz).rotateY(turn).translate(0, DIST, 0).scale(22f, 1f, 22f);
            canvas.drawSky(SkyMesh.quad(), m, colour(new float[]{1f, 0.93f, 0.82f}, k), params(CORONA, p2, t, bright, 1, detail));
        }
    }

    /** A sky-wide layer: turned around the vertical by {@code turn} (radians) plus the parallax, sized to the sky. */
    private static Matrix4f layer(float turn, double px, double pz) {
        return new Matrix4f().rotateY(turn + (float) px).rotateX((float) pz).scale(DIST);
    }

    // ---- small things --------------------------------------------------------------------------------------

    /** Drifting sparks: each lives about 12 s at a place, fading in and out, then reappears elsewhere. */
    private static void sparks(Canvas canvas, SkyConfig c, AtmosphereState.Quality q, float t, float spin, double px, double pz,
                               float vis, float[] p1, float[] p2, float detail) {
        int n = sparkCount(c.particleDensity, q);
        boolean dust = c.base() == SkyPreset.NEBULA;
        for (int i = 0; i < n; i++) {
            float life = 12f + (i % 5);
            float age = (t + i * 3.7f) / life;
            long cycle = (long) Math.floor(age);
            float phase = age - cycle;
            Random r = new Random(cycle * 7919L + i * 104729L);
            float az = r.nextFloat() * 360f + t * 0.4f * spin * (r.nextBoolean() ? 1 : -1);
            float el = 12f + r.nextFloat() * 60f;
            float size = (dust ? 0.5f : 0.9f) + r.nextFloat() * (dust ? 0.6f : 1.3f);
            float a = (float) Math.sin(phase * Math.PI); // in and out
            float[] col = r.nextFloat() < 0.5f ? p1 : p2;
            Matrix4f m = direction(az, el, px, pz).translate(0, DIST, 0).scale(size, 1f, size);
            canvas.drawSky(SkyMesh.quad(), m, colour(col, a * a * vis * (dust ? 0.6f : 0.9f) * c.glow), params(SPARK, col, t, c.glow, 1, detail));
        }
    }

    /** How many sparks for a density and quality, never more than {@link #MAX_SPARKS}. Tested. */
    static int sparkCount(float density, AtmosphereState.Quality q) {
        float scale = q == AtmosphereState.Quality.LOW ? 0.5f : q == AtmosphereState.Quality.HIGH ? 1.4f : 1f;
        return Math.max(0, Math.min(MAX_SPARKS, Math.round(18 * density * scale)));
    }

    /** One meteor now and then (about every 6 s at density 1), crossing part of the sky in 1.4 s. */
    private static void meteors(Canvas canvas, SkyConfig c, float t, double px, double pz, float vis, float[] p1, float detail) {
        float[] m = meteor(t, Math.max(0.2f, c.particleDensity));
        if (m == null) return;
        float el = m[1] - m[3] * 14f;
        float az = m[0] + m[3] * 18f;
        float a = (float) Math.sin(m[3] * Math.PI) * vis;
        float[] col = mixRgb(new float[]{1f, 1f, 1f}, p1, 0.35f);
        Matrix4f mat = direction(az, el, px, pz).rotateY((float) Math.toRadians(m[2])).translate(0, DIST, 0).scale(9f, 1f, 0.55f);
        canvas.drawSky(SkyMesh.quad(), mat, colour(col, a * c.glow), params(STREAK, col, t, c.glow, 1, detail));
    }

    /**
     * The meteor at time {@code t} (seconds), or null between meteors: {azimuth, elevation, heading, progress}. Each
     * time slot holds at most one, at a random moment inside it, the same every time for the same slot. Tested.
     */
    static float[] meteor(float t, float density) {
        float slot = 6f / density;
        long k = (long) Math.floor(t / slot);
        Random r = new Random(k * 6151L + 17);
        float start = k * slot + r.nextFloat() * Math.max(0f, slot - 1.6f);
        float p = (t - start) / 1.4f;
        if (p < 0f || p > 1f) return null;
        return new float[]{r.nextFloat() * 360f, 30f + r.nextFloat() * 35f, -30f + r.nextFloat() * 60f, p};
    }

    /** Custom Skies' own moon, by its style, with its halo; Cobalmoon's adds a tilted ring. */
    private static void moon(Canvas canvas, SkyConfig c, float t, double px, double pz, float k, float[] p1, float[] p2,
                             boolean animate, float detail) {
        float az = c.moonAzimuth, el = c.moonElevation, size = 9f * c.moonSize;
        float[] mc = rgb(c.moonColor);
        if (c.halo) {
            float breathe = animate ? 0.9f + 0.1f * (float) Math.sin(t * 0.25) : 1f;
            float[] hc = c.moonStyle == SkyPreset.MoonStyle.VOID ? mc : mixRgb(mc, p1, 0.5f);
            celestial(canvas, GLOW, az, el, size * 3.3f * c.haloSize, px, pz, hc, 0.42f * k * breathe * c.glow, t, detail);
        }
        if (!c.moon) return;
        float style = switch (c.moonStyle) {
            case CLASSIC -> 0f;
            case COBALT -> 1f;
            case CRESCENT -> 2f;
            case ECLIPSED -> 3f;
            case VOID -> 4f;
        };
        float[] tint = c.moonStyle == SkyPreset.MoonStyle.ECLIPSED ? glowed(mixRgb(mc, p1, 0.4f), c.glow) : mc;
        float strength = c.moonStyle == SkyPreset.MoonStyle.VOID ? 0.78f : c.moonStyle == SkyPreset.MoonStyle.ECLIPSED ? 0.95f * k : 0.85f;
        Matrix4f m = direction(az, el, px, pz).translate(0, DIST, 0).scale(size * (style == 3f ? 1.35f : 1f), 1f, size * (style == 3f ? 1.35f : 1f));
        if (style == 3f) {
            // the eclipse: first a dark disc that covers the sky behind it, then the bright rim around it
            canvas.drawSky(SkyMesh.quad(), m, colour(new float[]{0.02f, 0.03f, 0.08f}, Math.min(1f, 0.92f * vis(c))),
                    params(MOON, p2, t, c.glow, 1, detail, 5f, 0, 0, 0, 1f));
        }
        canvas.drawSky(SkyMesh.quad(), m, colour(tint, strength), params(MOON, p2, t, c.glow, 1, detail, style));
        if (style == 3f && c.base() == SkyPreset.COBALMOON) {
            // the signature: a thin tilted ring around the eclipsed moon, turning very slowly
            float tilt = (float) Math.toRadians(-18 + (animate ? Math.sin(t * 0.05) * 3 : 0));
            Matrix4f r = direction(az, el, px, pz).translate(0, DIST, 0).rotateY(tilt).scale(size * 2.9f, 1f, size * 0.62f);
            canvas.drawSky(SkyMesh.quad(), r, colour(p2, 0.55f * k), params(RING, p2, t, c.glow, 1, detail, 0.6f));
        }
    }

    /** How much of the custom sky shows, with its opacity (the eclipse disc follows it like the rest). */
    private static float vis(SkyConfig c) { return Atmosphere.shown() * c.opacity; }

    /** Vanilla Enhanced: a glow around Minecraft's own sun by day and its moon by night, following them. */
    private static void vanillaHalos(Canvas canvas, SkyConfig c, float t, float k, float[] p1, float[] p2, float detail) {
        float sun = Atmosphere.sunAngle();
        if (Float.isNaN(sun)) return;
        float day = Atmosphere.daylight();
        for (int i = 0; i < 2; i++) {
            float angle = sun + (i == 0 ? 0f : (float) Math.PI);
            float a = (i == 0 ? day : 1f - day) * (i == 0 ? 0.42f : 0.3f) * k;
            if (a <= 0.004f) continue;
            float[] col = i == 0 ? p1 : p2;
            float s = (i == 0 ? 34f : 24f) * c.haloSize;
            Matrix4f m = new Matrix4f().rotateY((float) Math.toRadians(-90)).rotateX(angle).translate(0, DIST, 0).scale(s, 1f, s);
            canvas.drawSky(SkyMesh.quad(), m, colour(col, a * c.glow), params(GLOW, col, t, c.glow, 1, detail));
        }
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private static void celestial(Canvas canvas, int mode, float azimuth, float elevation, float size, double px, double pz,
                                  float[] rgb, float strength, float t, float detail) {
        Matrix4f m = direction(azimuth, elevation, px, pz).translate(0, DIST, 0).scale(size, 1f, size);
        canvas.drawSky(SkyMesh.quad(), m, colour(rgb, strength), params(mode, rgb, t, 1, 1, detail));
    }

    /** Rotation that turns "straight up" into the given direction (degrees), plus a little parallax. */
    private static Matrix4f direction(float azimuth, float elevation, double px, double pz) {
        return new Matrix4f()
                .rotateY((float) Math.toRadians(-azimuth) + (float) px * 0.8f)
                .rotateX((float) Math.toRadians(-(90 - elevation)) + (float) pz * 0.8f);
    }

    static float[] rgb(int c) {
        return new float[]{((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f};
    }

    static float[] mixRgb(float[] a, float[] b, float t) {
        return new float[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    /** A colour pushed towards white by brightness above 1 (cores of light look white-hot). Tested. */
    static float[] glowed(float[] c, float brightness) {
        float w = Math.max(0f, Math.min(1f, (brightness - 1f) * 0.5f));
        return mixRgb(c, new float[]{1f, 1f, 1f}, w);
    }
}

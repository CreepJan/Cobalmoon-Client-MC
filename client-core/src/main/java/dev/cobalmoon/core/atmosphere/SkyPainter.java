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
 * Decides, each frame, which sky layers to draw and where. The geometry is static ({@link SkyMesh}) and the images
 * are made once ({@link SkyTextures}); per frame only a model matrix and a colour change for each layer, so the
 * animation, the cross-fades of the energy webs and the 3D parallax cost a handful of matrix operations. Each
 * Minecraft version supplies a {@link Canvas} that draws a mesh the way vanilla draws the sun (celestial pipeline:
 * textured, added onto the sky, no depth writes), which is why every effect here is light added to the sky.
 *
 * <p>Everything is multiplied by how much the custom sky shows now ({@link Atmosphere#shown()}: always, at night or
 * between two hours, with smooth fades), by the opacity and by the rain, so nothing ever switches abruptly.
 */
public final class SkyPainter {
    /** Draws one static mesh with a texture, a model matrix (camera-relative, before the view) and a colour. */
    public interface Canvas {
        void draw(SkyMesh mesh, String texture, Matrix4f model, float r, float g, float b, float a);

        /** Whether textures may be uploaded right now (false inside a render pass that forbids it). */
        default boolean canUpload() { return false; }
    }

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

    /** Every mesh the current sky can draw (so a renderer can upload them before its sky pass). */
    public static List<SkyMesh> meshes() {
        AtmosphereState.Quality q = Atmosphere.quality();
        List<SkyMesh> out = new ArrayList<>(List.of(SkyMesh.quad(), dome(q), SkyMesh.curtain(q == AtmosphereState.Quality.HIGH ? 24 : 14),
                SkyMesh.band(q.segments() * 2, 30)));
        SkyConfig c = Atmosphere.active();
        if (c != null) {
            out.add(starDome(q, c.starSize));
            out.add(webDome(q, c.filamentDensity));
        }
        return out;
    }

    private static int rings(AtmosphereState.Quality q) { return q == AtmosphereState.Quality.LOW ? 3 : 4; }

    private static SkyMesh dome(AtmosphereState.Quality q) { return SkyMesh.dome(q.segments(), rings(q)); }

    /** The star dome for a star size: bigger stars = fewer repeats of the star image. Tested through {@link #starTiles}. */
    private static SkyMesh starDome(AtmosphereState.Quality q, float size) {
        int[] t = starTiles(q.segments(), rings(q), size);
        return SkyMesh.domeTiled(q.segments(), rings(q), t[0], t[1]);
    }

    /** Repeats around and up for a star size (1 = the classic dome: one image per quad). Tested. */
    static int[] starTiles(int segments, int rings, float size) {
        float s = Math.max(0.5f, Math.min(2f, size));
        return new int[]{Math.max(2, Math.round(segments / s)), Math.max(1, Math.round(rings / s))};
    }

    /** The energy-web dome: the web image spans the whole height once, repeated round by the density. */
    private static SkyMesh webDome(AtmosphereState.Quality q, float density) {
        return SkyMesh.domeTiled(q.segments() * 2, 8, webTiles(density), 1f);
    }

    /** Web repeats around the horizon for a density (more repeats = more, smaller cells). Tested. */
    static int webTiles(float density) {
        return Math.max(2, Math.round(4 * Math.max(0.4f, Math.min(2f, density))));
    }

    /** Draws the custom layers of the current dimension, after vanilla's sky. */
    public static void paint(Canvas canvas, AtmosphereState.Dim dim) {
        SkyConfig c = Atmosphere.active();
        if (c == null || c.isVanilla() || dim == AtmosphereState.Dim.NETHER || Atmosphere.pausedByShaders()) return;
        Atmosphere atmo = Atmosphere.get();
        AtmosphereState st = atmo.state();
        AtmosphereState.Quality q = st.quality;
        if (canvas.canUpload()) SkyTextures.ensure();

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
        int layers = q.layers();
        SkyMesh dome = dome(q);
        SkyPreset base = c.base();
        float[] p1 = rgb(c.primary), p2 = c.gradient ? rgb(c.secondary) : p1;

        if (c.haze && base.uses(SkyPreset.Element.HAZE)) haze(canvas, c, q, k, p1);
        if (c.nebula) {
            for (int i = 0; i < layers; i++) {
                float depthMul = (i + 1f) / layers;
                Matrix4f m = new Matrix4f()
                        .rotateY((float) (t * 0.004 * spin * (i + 1) + i * 1.7 + px * depthMul))
                        .rotateX((float) (0.18 * i + pz * depthMul))
                        .scale(DIST * (1f - i * 0.04f));
                float[] tint = base == SkyPreset.NEBULA ? (i % 2 == 0 ? p1 : p2) : mixRgb(p1, new float[]{0.7f, 0.75f, 1f}, 0.5f);
                float strength = base == SkyPreset.NEBULA ? 0.75f : base == SkyPreset.VOID_MOON ? 0.22f : 0.4f;
                float a = strength * k * (i == 0 ? 1f : 0.55f);
                canvas.draw(dome, SkyTextures.NEBULA, m, tint[0], tint[1], tint[2], a);
            }
        }
        if (c.stars && c.starCount > 0.01f && c.starBrightness > 0.01f) stars(canvas, c, q, t, spin, px, pz, vis, st.animations);
        if (c.filaments && base.uses(SkyPreset.Element.FILAMENTS)) filaments(canvas, c, q, t, spin, px, pz, k, p1, p2);
        if (c.aurora) {
            SkyMesh curtain = SkyMesh.curtain(q == AtmosphereState.Quality.HIGH ? 24 : 14);
            int n = q.curtains();
            float[] mid = mixRgb(p1, p2, 0.5f);
            for (int i = 0; i < n; i++) {
                float sway = st.animations ? (float) Math.sin(t * 0.12 + i * 1.3) * 0.05f : 0f;
                Matrix4f m = new Matrix4f()
                        .rotateY((float) (-0.35 + i * (0.7 / Math.max(1, n - 1)) + sway + px * 0.6))
                        .scale(DIST * (0.92f + 0.05f * (i % 3)), DIST * (0.75f + 0.12f * (i % 2)), DIST * (0.92f + 0.05f * (i % 3)));
                float pulse = st.animations ? 0.55f + 0.45f * (float) Math.sin(t * 0.6 + i * 1.9) : 0.8f;
                float[] col = glowed(i % 3 == 0 ? p1 : i % 3 == 1 ? p2 : mid, c.glow);
                canvas.draw(curtain, SkyTextures.AURORA, m, col[0], col[1], col[2], Math.min(1f, 0.7f * k * pulse * Math.min(1f, c.glow)));
            }
        }
        if (c.particles && base.uses(SkyPreset.Element.PARTICLES)) sparks(canvas, c, q, t, spin, px, pz, vis, p1, p2);
        if (c.meteors && base.uses(SkyPreset.Element.METEORS)) meteors(canvas, c, t, px, pz, vis, p1);
        if (base.featuredMoon() && (c.moon || c.halo)) moon(canvas, c, t, px, pz, k, p1, p2, st.animations);
        if (base.keepsVanillaSky() && c.halo) vanillaHalos(canvas, c, k, p1, p2);
        if (c.corona) {
            celestial(canvas, SkyTextures.GLOW, 15, 36, 40f * c.haloSize, px, pz, 1f, 0.72f, 0.42f, Math.min(1f, 0.55f * k));
            float turn = st.animations ? t * 0.02f * spin : 0f;
            Matrix4f m = direction(15, 36, px, pz).rotateY(turn).translate(0, DIST, 0).scale(22f, 1f, 22f);
            canvas.draw(SkyMesh.quad(), SkyTextures.CORONA, m, 1f, 0.95f, 0.85f, Math.min(1f, k));
        }
    }

    // ---- layers ---------------------------------------------------------------------------------------------

    private static void stars(Canvas canvas, SkyConfig c, AtmosphereState.Quality q, float t, float spin, double px, double pz,
                              float vis, boolean animate) {
        SkyMesh dome = starDome(q, c.starSize);
        boolean sparse = c.starCount < 0.7f && SkyTextures.want(SkyTextures.STARS_SPARSE);
        String tex = sparse ? SkyTextures.STARS_SPARSE : SkyTextures.STARS;
        // more stars: more layers of the field, each turned differently; fewer: the sparse field, dimmer
        int layers = Math.max(1, Math.min(4, Math.round(q.layers() * Math.max(0.5f, c.starCount))));
        float amount = c.starCount < 0.7f ? Math.max(0.25f, c.starCount / 0.7f) : 1f;
        for (int i = 0; i < layers; i++) {
            float depthMul = (i + 1f) / layers;
            Matrix4f m = new Matrix4f()
                    .rotateY((float) (t * 0.0025 * spin * (i + 1) + i * 2.3 + px * depthMul * 1.6))
                    .rotateX((float) (0.11 * i + pz * depthMul * 1.6))
                    .scale(DIST * (1f - i * 0.05f));
            float twinkle = animate ? 0.85f + 0.15f * (float) Math.sin(t * 1.3 + i * 2.1) : 1f;
            float a = 0.95f * vis * Math.min(1.5f, c.intensity) * c.starBrightness * amount * (i == 0 ? 1f : 0.7f) * twinkle;
            canvas.draw(dome, tex, m, 1f, 1f, 1f, Math.min(1f, a) * (sparse ? SkyTextures.fadeIn(tex) : 1f));
        }
    }

    /**
     * Electric Web and Amber Plasma: two images of filaments, each drawn as a wide glow (secondary colour) and a thin
     * bright core (primary colour, towards white with the brightness). The two cross-fade slowly while turning in
     * opposite directions, so the filaments seem to shift and branch without any flash.
     */
    private static void filaments(Canvas canvas, SkyConfig c, AtmosphereState.Quality q, float t, float spin, double px, double pz,
                                  float k, float[] p1, float[] p2) {
        boolean web = c.base() == SkyPreset.ELECTRIC_WEB;
        String[] cores = web ? new String[]{SkyTextures.WEB_A, SkyTextures.WEB_B} : new String[]{SkyTextures.PLASMA_A, SkyTextures.PLASMA_B};
        String[] glows = web ? new String[]{SkyTextures.WEB_A_GLOW, SkyTextures.WEB_B_GLOW} : new String[]{SkyTextures.PLASMA_A_GLOW, SkyTextures.PLASMA_B_GLOW};
        SkyMesh mesh = webDome(q, c.filamentDensity);
        float mixAB = crossFade(t);
        float[] core = glowed(p1, 0.6f + 0.4f * c.glow);
        float bright = c.filamentBrightness;
        for (int i = 0; i < 2; i++) {
            if (!SkyTextures.want(cores[i]) | !SkyTextures.want(glows[i])) continue;
            float weight = i == 0 ? mixAB : 1f - mixAB;
            float in = Math.min(SkyTextures.fadeIn(cores[i]), SkyTextures.fadeIn(glows[i]));
            float dir = i == 0 ? 1f : -1f;
            Matrix4f m = new Matrix4f()
                    .rotateY((float) (dir * t * 0.006 * spin + i * 0.9 + px * 0.7))
                    .rotateX((float) (pz * 0.7))
                    .scale(DIST * (1f - i * 0.03f));
            float breathe = 0.85f + 0.15f * (float) Math.sin(t * 0.35 + i * 2.4);
            float a = k * weight * in * breathe;
            canvas.draw(mesh, glows[i], m, p2[0], p2[1], p2[2], Math.min(1f, a * 0.8f * Math.min(1.5f, bright)));
            canvas.draw(mesh, cores[i], m, core[0], core[1], core[2], Math.min(1f, a * bright));
        }
    }

    /** Weight of the first web image: a slow, smooth back-and-forth (one full swap about every 26 s). Tested. */
    static float crossFade(float t) {
        float s = 0.5f + 0.5f * (float) Math.sin(t * 0.12);
        return 0.2f + 0.6f * s * s * (3 - 2 * s); // never fully gone: there is always some web on the sky
    }

    /** Drifting sparks: each lives about 12 s at a place, fading in and out, then reappears elsewhere. */
    private static void sparks(Canvas canvas, SkyConfig c, AtmosphereState.Quality q, float t, float spin, double px, double pz,
                               float vis, float[] p1, float[] p2) {
        if (!SkyTextures.want(SkyTextures.SPARK)) return;
        float in = SkyTextures.fadeIn(SkyTextures.SPARK);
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
            canvas.draw(SkyMesh.quad(), SkyTextures.SPARK, m, col[0], col[1], col[2], Math.min(1f, a * a * vis * in * (dust ? 0.6f : 0.9f) * c.glow));
        }
    }

    /** How many sparks for a density and quality, never more than {@link #MAX_SPARKS}. Tested. */
    static int sparkCount(float density, AtmosphereState.Quality q) {
        float scale = q == AtmosphereState.Quality.LOW ? 0.5f : q == AtmosphereState.Quality.HIGH ? 1.4f : 1f;
        return Math.max(0, Math.min(MAX_SPARKS, Math.round(18 * density * scale)));
    }

    /** One meteor now and then (about every 6 s at density 1), crossing part of the sky in 1.4 s. */
    private static void meteors(Canvas canvas, SkyConfig c, float t, double px, double pz, float vis, float[] p1) {
        if (!SkyTextures.want(SkyTextures.STREAK)) return;
        float[] m = meteor(t, Math.max(0.2f, c.particleDensity));
        if (m == null) return;
        // m: azimuth, elevation, heading (deg), progress 0..1
        float el = m[1] - m[3] * 14f;
        float az = m[0] + m[3] * 18f;
        float a = (float) Math.sin(m[3] * Math.PI) * vis * SkyTextures.fadeIn(SkyTextures.STREAK);
        float[] col = mixRgb(new float[]{1f, 1f, 1f}, p1, 0.35f);
        Matrix4f mat = direction(az, el, px, pz).rotateY((float) Math.toRadians(m[2])).translate(0, DIST, 0).scale(9f, 1f, 0.55f);
        canvas.draw(SkyMesh.quad(), SkyTextures.STREAK, mat, col[0], col[1], col[2], Math.min(1f, a * c.glow));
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
    private static void moon(Canvas canvas, SkyConfig c, float t, double px, double pz, float k, float[] p1, float[] p2, boolean animate) {
        float az = c.moonAzimuth, el = c.moonElevation, size = 9f * c.moonSize;
        float[] mc = rgb(c.moonColor);
        if (c.halo) {
            float breathe = animate ? 0.9f + 0.1f * (float) Math.sin(t * 0.25) : 1f;
            float[] hc = c.moonStyle == SkyPreset.MoonStyle.VOID ? glowed(mc, 1f) : mixRgb(mc, p1, 0.5f);
            celestial(canvas, SkyTextures.GLOW, az, el, size * 3.3f * c.haloSize, px, pz, hc[0] * 0.55f, hc[1] * 0.55f, hc[2] * 0.6f,
                    Math.min(1f, 0.5f * k * breathe * c.glow));
        }
        if (!c.moon) return;
        switch (c.moonStyle) {
            case ECLIPSED -> {
                if (SkyTextures.want(SkyTextures.RING)) {
                    float in = SkyTextures.fadeIn(SkyTextures.RING);
                    float[] rim = glowed(mixRgb(mc, p1, 0.4f), c.glow);
                    celestial(canvas, SkyTextures.RING, az, el, size * 1.45f, px, pz, rim[0], rim[1], rim[2], Math.min(1f, 0.95f * k * in));
                    if (c.base() == SkyPreset.COBALMOON) {
                        // the signature: a thin tilted ring around the eclipsed moon, turning very slowly
                        float tilt = (float) Math.toRadians(-18 + (animate ? Math.sin(t * 0.05) * 3 : 0));
                        Matrix4f m = direction(az, el, px, pz).translate(0, DIST, 0).rotateY(tilt).scale(size * 2.9f, 1f, size * 0.62f);
                        canvas.draw(SkyMesh.quad(), SkyTextures.RING, m, p2[0], p2[1], p2[2], Math.min(1f, 0.55f * k * in));
                    }
                }
                celestial(canvas, SkyTextures.MOON, az, el, size, px, pz, mc[0] * 0.14f, mc[1] * 0.16f, mc[2] * 0.24f, 0.9f);
            }
            case CRESCENT -> {
                if (SkyTextures.want(SkyTextures.CRESCENT)) {
                    celestial(canvas, SkyTextures.CRESCENT, az, el, size, px, pz, mc[0], mc[1], mc[2],
                            0.95f * SkyTextures.fadeIn(SkyTextures.CRESCENT));
                }
            }
            case VOID -> celestial(canvas, SkyTextures.MOON, az, el, size, px, pz, mc[0], mc[1], mc[2], 1f);
            case COBALT -> celestial(canvas, SkyTextures.MOON, az, el, size, px, pz, mc[0] * 0.75f, mc[1] * 0.8f, mc[2] * 0.95f, 0.9f);
            default -> celestial(canvas, SkyTextures.MOON, az, el, size, px, pz, mc[0] * 0.66f, mc[1] * 0.68f, mc[2] * 0.72f, 0.9f);
        }
    }

    /** Vanilla Enhanced: a warm haze all round the horizon, strongest by day. */
    private static void haze(Canvas canvas, SkyConfig c, AtmosphereState.Quality q, float k, float[] p1) {
        if (!SkyTextures.want(SkyTextures.HAZE)) return;
        float day = Math.max(0.25f, Atmosphere.daylight());
        Matrix4f m = new Matrix4f().scale(DIST);
        canvas.draw(SkyMesh.band(q.segments() * 2, 30), SkyTextures.HAZE, m, p1[0], p1[1], p1[2],
                Math.min(1f, 0.45f * k * day * SkyTextures.fadeIn(SkyTextures.HAZE)));
    }

    /** Vanilla Enhanced: a glow around Minecraft's own sun by day and its moon by night, following them. */
    private static void vanillaHalos(Canvas canvas, SkyConfig c, float k, float[] p1, float[] p2) {
        float sun = Atmosphere.sunAngle();
        if (Float.isNaN(sun)) return;
        float day = Atmosphere.daylight();
        for (int i = 0; i < 2; i++) {
            float angle = sun + (i == 0 ? 0f : (float) Math.PI);
            float a = (i == 0 ? day : 1f - day) * (i == 0 ? 0.42f : 0.3f) * k;
            if (a <= 0.004f) continue;
            float[] col = i == 0 ? p1 : p2;
            Matrix4f m = new Matrix4f().rotateY((float) Math.toRadians(-90)).rotateX(angle).translate(0, DIST, 0)
                    .scale((i == 0 ? 34f : 24f) * c.haloSize, 1f, (i == 0 ? 34f : 24f) * c.haloSize);
            canvas.draw(SkyMesh.quad(), SkyTextures.GLOW, m, col[0], col[1], col[2], Math.min(1f, a * c.glow));
        }
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private static void celestial(Canvas canvas, String tex, float azimuth, float elevation, float size,
                                  double px, double pz, float r, float g, float b, float a) {
        Matrix4f m = direction(azimuth, elevation, px, pz).translate(0, DIST, 0).scale(size, 1f, size);
        canvas.draw(SkyMesh.quad(), tex, m, r, g, b, a);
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

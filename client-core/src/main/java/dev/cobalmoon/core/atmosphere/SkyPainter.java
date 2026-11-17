/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

/**
 * Decides, each frame, which sky layers to draw and where. The geometry is static ({@link SkyMesh}); only a
 * model matrix and a colour change per frame, so animation and the 3D parallax cost a handful of matrix
 * operations. Each Minecraft version supplies a {@link Canvas} that draws a mesh the way vanilla draws the
 * sun (celestial pipeline: textured, added onto the sky, no depth writes).
 */
public final class SkyPainter {
    /** Draws one static mesh with a texture, a model matrix (camera-relative, before the view) and a colour. */
    public interface Canvas {
        void draw(SkyMesh mesh, String texture, Matrix4f model, float r, float g, float b, float a);
    }

    private static final float DIST = 100f; // like vanilla's sun and moon
    private static final long START = System.nanoTime();

    private SkyPainter() {}

    /** True when there is anything to draw in this dimension (cheap; lets mixins skip all work). */
    public static boolean wantsLayers(AtmosphereState.Dim dim) {
        SkyConfig c = Atmosphere.active();
        if (c == null || c.isVanilla() || dim == AtmosphereState.Dim.NETHER) return false;
        return c.stars || c.nebula || c.aurora || c.corona || (c.moon && c.base().featuredMoon());
    }

    /** Every mesh the current quality level can draw (so a renderer can upload them before its sky pass). */
    public static java.util.List<SkyMesh> meshes() {
        AtmosphereState.Quality q = Atmosphere.quality();
        return java.util.List.of(SkyMesh.quad(), SkyMesh.dome(q.segments(), q == AtmosphereState.Quality.LOW ? 3 : 4),
                SkyMesh.curtain(q == AtmosphereState.Quality.HIGH ? 24 : 14));
    }

    /** Draws the custom layers of the current dimension, after vanilla's sky. */
    public static void paint(Canvas canvas, AtmosphereState.Dim dim) {
        SkyConfig c = Atmosphere.active();
        if (c == null || c.isVanilla() || dim == AtmosphereState.Dim.NETHER) return;
        Atmosphere atmo = Atmosphere.get();
        AtmosphereState st = atmo.state();
        AtmosphereState.Quality q = st.quality;
        SkyTextures.ensure();

        float t = st.animations ? (System.nanoTime() - START) / 1e9f * c.animationSpeed : 0f;
        Minecraft mc = Minecraft.getInstance();
        float rain = mc.level != null ? mc.level.getRainLevel(1f) : 0f;
        float fade = 1f - 0.75f * rain;
        float k = Math.min(1.5f, c.intensity) * fade;

        // 3D depth: the layers turn very slightly against each other as you move, nearest ones more.
        double px = 0, pz = 0;
        var viewer = mc.getCameraEntity();
        if (st.depth3d && c.depth > 0f && viewer != null) {
            px = viewer.getX() * 0.00035 * c.depth;
            pz = viewer.getZ() * 0.00035 * c.depth;
        }
        int layers = q.layers();
        SkyMesh dome = SkyMesh.dome(q.segments(), q == AtmosphereState.Quality.LOW ? 3 : 4);
        SkyPreset base = c.base();

        if (c.nebula) {
            float[] tint = base == SkyPreset.COBALMOON ? new float[]{0.6f, 0.72f, 1f} : base == SkyPreset.NEBULA ? new float[]{1f, 1f, 1f}
                    : new float[]{0.85f, 0.85f, 1f};
            for (int i = 0; i < layers; i++) {
                float depthMul = (i + 1f) / layers;
                Matrix4f m = new Matrix4f()
                        .rotateY((float) (t * 0.004 * (i + 1) + i * 1.7 + px * depthMul))
                        .rotateX((float) (0.18 * i + pz * depthMul))
                        .scale(DIST * (1f - i * 0.04f));
                float a = (base == SkyPreset.NEBULA ? 0.75f : 0.4f) * k * (i == 0 ? 1f : 0.55f);
                canvas.draw(dome, SkyTextures.NEBULA, m, tint[0], tint[1], tint[2], a);
            }
        }
        if (c.stars) {
            for (int i = 0; i < layers; i++) {
                float depthMul = (i + 1f) / layers;
                Matrix4f m = new Matrix4f()
                        .rotateY((float) (t * 0.0025 * (i + 1) + i * 2.3 + px * depthMul * 1.6))
                        .rotateX((float) (0.11 * i + pz * depthMul * 1.6))
                        .scale(DIST * (1f - i * 0.05f));
                float twinkle = st.animations ? 0.85f + 0.15f * (float) Math.sin(t * 1.3 + i * 2.1) : 1f;
                canvas.draw(dome, SkyTextures.STARS, m, 1f, 1f, 1f, Math.min(1f, 0.95f * k * (i == 0 ? 1f : 0.7f) * twinkle));
            }
        }
        if (c.aurora) {
            SkyMesh curtain = SkyMesh.curtain(q == AtmosphereState.Quality.HIGH ? 24 : 14);
            int n = q.curtains();
            for (int i = 0; i < n; i++) {
                float sway = st.animations ? (float) Math.sin(t * 0.12 + i * 1.3) * 0.05f : 0f;
                Matrix4f m = new Matrix4f()
                        .rotateY((float) (-0.35 + i * (0.7 / Math.max(1, n - 1)) + sway + px * 0.6))
                        .scale(DIST * (0.92f + 0.05f * (i % 3)), DIST * (0.75f + 0.12f * (i % 2)), DIST * (0.92f + 0.05f * (i % 3)));
                float pulse = st.animations ? 0.55f + 0.45f * (float) Math.sin(t * 0.6 + i * 1.9) : 0.8f;
                float[] col = switch (i % 3) {
                    case 0 -> new float[]{0.3f, 1f, 0.72f};
                    case 1 -> new float[]{0.55f, 0.45f, 1f};
                    default -> new float[]{0.35f, 0.85f, 1f};
                };
                canvas.draw(curtain, SkyTextures.AURORA, m, col[0], col[1], col[2], Math.min(1f, 0.7f * k * pulse));
            }
        }
        if (c.moon && base.featuredMoon()) {
            // The sky pass adds light: on a bright cobalt sky a full-white moon saturates into a flat disc, so the
            // halo and the disc add only part of their colour and the craters and shading stay readable.
            celestial(canvas, SkyTextures.GLOW, -35, 34, 30f, px, pz, 0.3f, 0.42f, 0.8f, Math.min(1f, 0.45f * k));
            celestial(canvas, SkyTextures.MOON, -35, 34, 9f, px, pz, 0.62f, 0.66f, 0.74f, 0.9f);
        }
        if (c.corona) {
            celestial(canvas, SkyTextures.GLOW, 15, 36, 40f, px, pz, 1f, 0.72f, 0.42f, Math.min(1f, 0.55f * k));
            float spin = st.animations ? t * 0.02f : 0f;
            Matrix4f m = direction(15, 36, px, pz).rotateY(spin).translate(0, DIST, 0).scale(22f, 1f, 22f);
            canvas.draw(SkyMesh.quad(), SkyTextures.CORONA, m, 1f, 0.95f, 0.85f, Math.min(1f, k));
        }
    }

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
}

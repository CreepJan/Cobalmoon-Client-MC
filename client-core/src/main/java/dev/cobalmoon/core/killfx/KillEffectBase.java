/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.fx.SoftBrush;
import dev.cobalmoon.core.landing.LandingGeometry;
import dev.cobalmoon.core.modules.PlayerKillEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * What the player kill effects share, so a new effect only writes its own look: settings with a prefix and shared
 * labels (saved with the config and profiles), the eliminated player's replica (its skin, or a neutral figure), the light
 * where it happened, and a few soft shapes on top of {@link SoftBrush} (boxes, outlines, shards, polygons).
 *
 * <p>Settings: {@code <id>_<key>}, labelled {@code cobalmoon.pkfx.s.<key>} (and {@code .<value>} for choices), so the
 * same kind of option reads the same in every effect. The panel shows {@link #look} and {@link #motion} as two groups.
 */
public abstract class KillEffectBase extends SoftBrush implements PlayerKillEffect {
    private final String id;
    private final PlayerKillEffects.SettingFactory factory;
    protected final List<Setting<?>> look = new ArrayList<>(), motion = new ArrayList<>();

    protected KillEffectBase(String id, PlayerKillEffects.SettingFactory factory) {
        this.id = id;
        this.factory = factory;
        discSegs = 12;
        halo = true;
        glowAmt = 0.6f;
    }

    @Override public final String id() { return id; }

    @Override
    public List<Setting<?>> settings() {
        List<Setting<?>> all = new ArrayList<>(look);
        all.addAll(motion);
        return all;
    }

    @Override public List<List<Setting<?>>> sections() { return List.of(look, motion); }

    @Override public String sectionTitle(int i) { return i == 0 ? "cobalmoon.pkfx.section.look" : "cobalmoon.pkfx.section.motion"; }

    // ---- settings ----------------------------------------------------------------------------------------

    protected ColorSetting color(List<Setting<?>> group, String key, int def) {
        return add(group, new ColorSetting(id + "_" + key, "cobalmoon.pkfx.s." + key, def));
    }

    protected NumberSetting number(List<Setting<?>> group, String key, double def, double min, double max, double step) {
        return add(group, new NumberSetting(id + "_" + key, "cobalmoon.pkfx.s." + key, def, min, max, step));
    }

    protected BooleanSetting bool(List<Setting<?>> group, String key, boolean def) {
        return add(group, new BooleanSetting(id + "_" + key, "cobalmoon.pkfx.s." + key, def));
    }

    protected <E extends Enum<E>> EnumSetting<E> choice(List<Setting<?>> group, String key, E def) {
        return add(group, new EnumSetting<>(id + "_" + key, "cobalmoon.pkfx.s." + key, def,
                e -> "cobalmoon.pkfx.s." + key + "." + e.name().toLowerCase(Locale.ROOT)));
    }

    private <S extends Setting<?>> S add(List<Setting<?>> group, S s) {
        group.add(factory.add(s));
        return s;
    }

    // ---- the replica -------------------------------------------------------------------------------------

    /** Light at the place of the kill (block and sky), so the replica is lit like the world around it. */
    protected static int light(KillSnapshot s) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0xF000F0 : dev.cobalmoon.core.compat.Platform.lightAt(mc.level, BlockPos.containing(s.x(), s.y() + 1, s.z()));
    }

    /**
     * The eliminated player's replica (its skin, or a neutral figure), standing where it fell and facing where it
     * faced, moved by (dx, dy, dz), turned by {@code extraYaw} degrees, scaled by {@code scale} from its feet (or from
     * {@code pivotY} up its body), faded by {@code alpha}. {@code pose} sets its parts (null: standing still).
     */
    protected static void replica(KillCanvas c, KillSnapshot s, double dx, double dy, double dz, float extraYaw, float scale, float pivotY,
                                  float alpha, Consumer<PlayerModel> pose) {
        if (alpha <= 0.01f || scale <= 0.005f) return;
        int a = Math.round(255 * Math.min(1f, alpha));
        Matrix4f place = new Matrix4f()
                .translate((float) (s.x() + dx - c.camX()), (float) (s.y() + dy - c.camY()), (float) (s.z() + dz - c.camZ()))
                .translate(0, pivotY, 0).scale(scale).translate(0, -pivotY, 0)
                .rotateY((float) Math.toRadians(180f - s.bodyYaw() - extraYaw))
                .scale(-1, -1, 1).translate(0, -1.501f, 0);
        c.player(s.skin(), s.slim(), place, pose == null ? m -> {} : pose, light(s), (a << 24) | 0xFFFFFF);
    }

    /** Points spread over a standing player's body (head, torso, arms, legs), for pieces that leave it. Tested. */
    protected static float[] bodyPoint(float r1, float r2, float r3, float yawDeg) {
        float x, y, z;
        if (r1 < 0.18f) { // head
            x = (r2 - 0.5f) * 0.5f; y = 1.5f + r3 * 0.45f; z = (r3 - 0.5f) * 0.5f;
        } else if (r1 < 0.55f) { // torso
            x = (r2 - 0.5f) * 0.5f; y = 0.75f + r3 * 0.72f; z = (r3 - 0.5f) * 0.25f;
        } else if (r1 < 0.75f) { // arms
            x = (r2 < 0.5f ? -1 : 1) * (0.3f + r3 * 0.12f); y = 0.8f + r2 * 0.65f; z = (r3 - 0.5f) * 0.22f;
        } else { // legs
            x = (r2 - 0.5f) * 0.45f; y = r3 * 0.75f; z = (r2 - 0.5f) * 0.22f;
        }
        double yaw = Math.toRadians(yawDeg);
        float cos = (float) Math.cos(yaw), sin = (float) Math.sin(yaw);
        return new float[]{x * cos - z * sin, y, x * sin + z * cos};
    }

    // ---- shapes ------------------------------------------------------------------------------------------

    protected static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** A regular outline (n sides, or a star when {@code star}) of radius r: flat on the ground or facing the camera. */
    protected void polygon(LandingGeometry.Sink out, float x, float y, float z, float r, int n, boolean star, float rotation,
                           float width, int color, boolean flat) {
        int pointsN = star ? n * 2 : n;
        float[] b = flat ? null : basis(styleBasis, x, y, z);
        for (int i = 0; i < pointsN; i++) {
            double th = rotation + Math.PI * 2 * i / pointsN;
            float rr = star && i % 2 == 1 ? r * 0.48f : r;
            float cu = (float) Math.cos(th) * rr, su = (float) Math.sin(th) * rr;
            if (flat) {
                pts[i * 3] = x + cu;
                pts[i * 3 + 1] = y;
                pts[i * 3 + 2] = z + su;
            } else {
                planar(b, x, y, z, i, cu, su);
            }
            wid[i] = width;
            cols[i] = color;
        }
        ribbon(pointsN, true, flat, out);
    }

    /** A flat filled disc on the ground fading from {@code centre} to {@code rim} colour. */
    protected void groundDisc(LandingGeometry.Sink out, float x, float y, float z, float r, int segs, int centre, int rim) {
        for (int i = 0; i < segs; i++) {
            double t0 = Math.PI * 2 * i / segs, t1 = Math.PI * 2 * (i + 1) / segs;
            quad(out, x, y, z, x, y, z, x + (float) Math.cos(t1) * r, y, z + (float) Math.sin(t1) * r,
                    x + (float) Math.cos(t0) * r, y, z + (float) Math.sin(t0) * r, centre, centre, rim, rim);
        }
    }

    private final float[] spriteQ = new float[12];

    /**
     * One textured quad facing the camera at (x, y, z), {@code half} wide each way, turned by {@code rot} in its plane,
     * showing the texture rectangle (u0, v0)-(u1, v1).
     */
    protected void sprite(KillCanvas.SpriteSink out, float x, float y, float z, float half, float rot, float u0, float v0, float u1, float v1,
                          int argb, int light) {
        if ((argb >>> 24) < 2 && (argb & 0xFFFFFF) == 0) return;
        float[] b = basis(dotBasis, x, y, z);
        float c = (float) Math.cos(rot) * half, s = (float) Math.sin(rot) * half;
        // corners: (-1,-1), (1,-1), (1,1), (-1,1) in the plane, turned
        float rxU = b[0] * c + b[3] * s, ryU = b[1] * c + b[4] * s, rzU = b[2] * c + b[5] * s;   // right, turned
        float uxU = -b[0] * s + b[3] * c, uyU = -b[1] * s + b[4] * c, uzU = -b[2] * s + b[5] * c; // up, turned
        float[] q = spriteQ;
        q[0] = x - rxU - uxU; q[1] = y - ryU - uyU; q[2] = z - rzU - uzU;
        q[3] = x + rxU - uxU; q[4] = y + ryU - uyU; q[5] = z + rzU - uzU;
        q[6] = x + rxU + uxU; q[7] = y + ryU + uyU; q[8] = z + rzU + uzU;
        q[9] = x - rxU + uxU; q[10] = y - ryU + uyU; q[11] = z - rzU + uzU;
        out.quad(q, u0, v0, u1, v1, argb, light);
    }

    /** One textured quad lying flat (on the ground), {@code half} wide each way, seen from above, showing (u0, v0)-(u1, v1). */
    protected void flatSprite(KillCanvas.SpriteSink out, float x, float y, float z, float half, float u0, float v0, float u1, float v1,
                              int argb, int light) {
        float[] q = spriteQ;
        q[0] = x - half; q[1] = y; q[2] = z - half;
        q[3] = x + half; q[4] = y; q[5] = z - half;
        q[6] = x + half; q[7] = y; q[8] = z + half;
        q[9] = x - half; q[10] = y; q[11] = z + half;
        out.quad(q, u0, v0, u1, v1, argb, light);
    }

    /** A filled disc facing the camera, from {@code centre} to {@code rim} colour (no glow: it can be dark). */
    protected void faceDisc(LandingGeometry.Sink out, float x, float y, float z, float r, int segs, int centre, int rim) {
        float[] b = basis(dotBasis, x, y, z);
        for (int i = 0; i < segs; i++) {
            double t0 = Math.PI * 2 * i / segs, t1 = Math.PI * 2 * (i + 1) / segs;
            float c0 = (float) Math.cos(t0) * r, s0 = (float) Math.sin(t0) * r, c1 = (float) Math.cos(t1) * r, s1 = (float) Math.sin(t1) * r;
            quad(out, x, y, z, x, y, z, x + b[0] * c1 + b[3] * s1, y + b[1] * c1 + b[4] * s1, z + b[2] * c1 + b[5] * s1,
                    x + b[0] * c0 + b[3] * s0, y + b[1] * c0 + b[4] * s0, z + b[2] * c0 + b[5] * s0, centre, centre, rim, rim);
        }
    }

    /** One decorative piece: a shard, a diamond, a soft dot or a triangle, facing the camera. */
    protected void piece(LandingGeometry.Sink out, PieceShape shape, float x, float y, float z, float size, float rot, int color) {
        switch (shape) {
            case SQUARE -> shard(out, x, y, z, size, rot, color);
            case DIAMOND -> shard(out, x, y, z, size, (float) (Math.PI / 4), color);
            case DOT -> glowDot(x, y, z, size * 0.6f, color, (color >>> 24) / 255f, out);
            case TRIANGLE -> {
                float[] b = basis(dotBasis, x, y, z);
                float[] px = triX, py = triY, pz = triZ;
                for (int i = 0; i < 3; i++) {
                    double th = rot + Math.PI * 2 * i / 3;
                    float u = (float) Math.cos(th) * size, v = (float) Math.sin(th) * size;
                    px[i] = x + b[0] * u + b[3] * v;
                    py[i] = y + b[1] * u + b[4] * v;
                    pz[i] = z + b[2] * u + b[5] * v;
                }
                quad(out, px[0], py[0], pz[0], px[1], py[1], pz[1], px[2], py[2], pz[2], px[2], py[2], pz[2], color, color, color, color);
            }
        }
    }

    public enum PieceShape { SQUARE, DIAMOND, DOT, TRIANGLE }

    private final float[] triX = new float[3], triY = new float[3], triZ = new float[3];

    /** A small flat shard facing the camera, turned by {@code rot}: decoration that breaks off and falls or rises. */
    protected void shard(LandingGeometry.Sink out, float x, float y, float z, float w, float rot, int col) {
        float[] b = basis(dotBasis, x, y, z);
        float c = (float) Math.cos(rot) * w, s = (float) Math.sin(rot) * w;
        float ax = b[0] * c + b[3] * s, ay = b[1] * c + b[4] * s, az = b[2] * c + b[5] * s;
        float bx = -b[0] * s * 0.6f + b[3] * c * 0.6f, by = -b[1] * s * 0.6f + b[4] * c * 0.6f, bz = -b[2] * s * 0.6f + b[5] * c * 0.6f;
        quad(out, x + ax, y + ay, z + az, x + bx, y + by, z + bz, x - ax, y - ay, z - az, x - bx, y - by, z - bz, col, col, col, col);
    }

    private static final int[][] FACES = {{4, 5, 7, 6}, {0, 2, 3, 1}, {1, 3, 7, 5}, {0, 4, 6, 2}, {2, 6, 7, 3}, {0, 1, 5, 4}};
    private final float[][] corners = new float[8][3];

    /** A box around (x, y, z) with axes f (length), r (width), u (height), half sizes; top and front lighter. */
    protected void box(LandingGeometry.Sink out, float x, float y, float z, float fx, float fy, float fz, float rx, float ry, float rz,
                       float ux, float uy, float uz, float hw, float hh, float hlen, int light, int dark) {
        float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fl < 1e-5f) return;
        fx /= fl;
        fy /= fl;
        fz /= fl;
        for (int i = 0; i < 8; i++) {
            float a = (i & 1) == 0 ? -hlen : hlen, b = (i & 2) == 0 ? -hw : hw, d = (i & 4) == 0 ? -hh : hh;
            corners[i][0] = x + fx * a + rx * b + ux * d;
            corners[i][1] = y + fy * a + ry * b + uy * d;
            corners[i][2] = z + fz * a + rz * b + uz * d;
        }
        for (int f = 0; f < 6; f++) {
            int col = f == 0 || f == 2 ? light : dark;
            int[] q = FACES[f];
            quad(out, corners[q[0]][0], corners[q[0]][1], corners[q[0]][2], corners[q[1]][0], corners[q[1]][1], corners[q[1]][2],
                    corners[q[2]][0], corners[q[2]][1], corners[q[2]][2], corners[q[3]][0], corners[q[3]][1], corners[q[3]][2], col, col, col, col);
        }
    }

    /** An upright axis-aligned box (sides shaded), turned by {@code yaw} around its centre. */
    protected void uprightBox(LandingGeometry.Sink out, float x, float y, float z, float hw, float hh, float hd, float yaw, int light, int dark) {
        float c = (float) Math.cos(yaw), s = (float) Math.sin(yaw);
        box(out, x, y, z, s, 0, c, c, 0, -s, 0, 1, 0, hw, hh, hd, light, dark);
    }

    /**
     * A solid of revolution (a lathe): {@code profile} is pairs of (radius, height) from the bottom up; {@code sides}
     * around. Used for round shapes like chess pieces and capsules. Faces lighter towards the top.
     */
    protected void lathe(LandingGeometry.Sink out, float x, float y, float z, float[] profile, int sides, float scale, float spin, int light, int dark) {
        for (int k = 0; k + 3 < profile.length; k += 2) {
            float r0 = profile[k] * scale, y0 = y + profile[k + 1] * scale, r1 = profile[k + 2] * scale, y1 = y + profile[k + 3] * scale;
            float shade = (float) k / Math.max(1, profile.length - 2);
            int col = lerp(dark, light, shade);
            for (int i = 0; i < sides; i++) {
                double t0 = spin + Math.PI * 2 * i / sides, t1 = spin + Math.PI * 2 * (i + 1) / sides;
                float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0), c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
                int side = lerp(col, dark, 0.35f * (0.5f + 0.5f * c0));
                quad(out, x + c0 * r0, y0, z + s0 * r0, x + c1 * r0, y0, z + s1 * r0, x + c1 * r1, y1, z + s1 * r1, x + c0 * r1, y1, z + s0 * r1,
                        side, side, side, side);
            }
        }
        // caps
        float rt = profile[profile.length - 2] * scale, yt = y + profile[profile.length - 1] * scale;
        if (rt > 0.001f) groundDisc(out, x, yt, z, rt, sides, light, light);
    }

    /** Plays one of Cobalmoon's own sounds (only for you, through the game's sound settings). Silent at volume 0. */
    protected static void play(SoundEvent e, float volume) {
        if (volume <= 0.001f) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(e, 1f, volume));
    }
}

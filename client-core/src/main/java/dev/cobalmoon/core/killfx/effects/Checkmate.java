/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx.effects;

import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.killfx.KillCanvas;
import dev.cobalmoon.core.killfx.KillEffectBase;
import dev.cobalmoon.core.killfx.KillInstance;
import dev.cobalmoon.core.killfx.KillSnapshot;
import dev.cobalmoon.core.landing.LandingGeometry;
import dev.cobalmoon.core.modules.PlayerKillEffects;

/**
 * Checkmate: a chess piece (knight, rook or queen) comes down beside the replica, turning, and lands; a ring runs over
 * the ground; then the piece breaks into geometric shards that fade, and the replica with it. Ivory and gold by default.
 */
public final class Checkmate extends KillEffectBase {
    public enum Piece { KNIGHT, ROOK, QUEEN }

    final EnumSetting<Piece> piece;
    final ColorSetting color, color2;
    final NumberSetting scale, fragments, spin, speed, duration;
    public static final int MAX_FRAGMENTS = 24;

    static final float[] BASE = {0.0f, 0.0f, 0.36f, 0.0f, 0.36f, 0.07f, 0.29f, 0.12f, 0.25f, 0.2f};
    static final float[] ROOK = {0.25f, 0.2f, 0.2f, 0.3f, 0.19f, 0.85f, 0.26f, 0.9f, 0.26f, 1.05f, 0.0f, 1.05f};
    static final float[] QUEEN = {0.25f, 0.2f, 0.16f, 0.35f, 0.11f, 0.95f, 0.22f, 1.02f, 0.13f, 1.08f, 0.17f, 1.25f, 0.0f, 1.25f};
    static final float[] KNIGHT_BODY = {0.25f, 0.2f, 0.2f, 0.3f, 0.17f, 0.5f, 0.0f, 0.5f};

    public Checkmate(PlayerKillEffects.SettingFactory f) {
        super("checkmate", f);
        piece = choice(look, "piece", Piece.KNIGHT);
        color = color(look, "color", 0xFFF3EFE4);
        color2 = color(look, "color2", 0xFFFFC44D);
        scale = number(look, "scale", 1, 0.6, 1.6, 0.05);
        fragments = number(look, "fragments", 14, 4, MAX_FRAGMENTS, 1);
        spin = number(motion, "spin", 360, 0, 720, 15);
        speed = number(motion, "speed", 1, 0.5, 2, 0.1);
        duration = number(motion, "duration", 2.6, 1.6, 4, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float u = Math.min(1f, t / duration() * speed.get().floatValue());
        float sc = scale.get().floatValue();
        // beside the player, on its right
        double yaw = Math.toRadians(s.bodyYaw());
        float px = (float) (s.x() - Math.cos(yaw) * 1.1 - c.camX()), pz = (float) (s.z() - Math.sin(yaw) * 1.1 - c.camZ()), ground = (float) (s.y() - c.camY());
        float land = easeOut(smooth(0f, 0.3f, u));
        float py = ground + (1f - land) * 3.5f;
        float turn = (float) Math.toRadians(spin.get().floatValue()) * (1f - land) + (float) yaw;
        boolean whole = u < 0.62f;
        replica(c, s, 0, 0, 0, 0, 1f, 0, fade * (1f - smooth(0.58f, 0.75f, u)), null);
        int frags = Math.max(4, Math.min(MAX_FRAGMENTS, fragments.intValue()));
        c.quads(out -> {
            float a = fade * Math.min(1f, u / 0.05f);
            int light = alpha(color.get(), a), dark = alpha(lerp(color.get(), 0xFF000000, 0.35f), a);
            if (whole) drawPiece(out, px, py, pz, sc, turn, light, dark, a);
            // the ring along the ground when it lands
            float w = smooth(0.28f, 0.7f, u);
            if (w > 0f && w < 1f) polygon(out, px, ground + 0.04f, pz, 0.3f + 2.2f * sc * easeOut(w), 40, false, 0, 0.05f * sc,
                    alpha(color2.get(), fade * (1f - w)), true);
            // the shatter: shards thrown out and falling, fading
            float e = (u - 0.62f) * duration() / speed.get().floatValue();
            if (!whole) {
                float life = Math.min(1f, (u - 0.62f) / 0.38f);
                for (int i = 0; i < frags; i++) {
                    float r1 = k.random(i * 3), r2 = k.random(i * 3 + 1), r3 = k.random(i * 3 + 2);
                    double ang = r1 * Math.PI * 2;
                    float sp = (1.2f + 2.2f * r2) * sc;
                    float x = px + (float) Math.cos(ang) * sp * e, z = pz + (float) Math.sin(ang) * sp * e;
                    float y = Math.max(ground + 0.03f, ground + r3 * 1.1f * sc + 2.5f * e - 5f * e * e);
                    int col = alpha(i % 4 == 0 ? color2.get() : color.get(), fade * (1f - life));
                    shard(out, x, y, z, (0.06f + 0.06f * r2) * sc, e * (4f + r3 * 6f) + r1 * 6f, col);
                }
            }
        });
    }

    private void drawPiece(LandingGeometry.Sink out, float x, float y, float z, float sc, float turn, int light, int dark, float a) {
        int accent = alpha(color2.get(), a);
        lathe(out, x, y, z, BASE, 14, sc, turn, light, dark);
        switch (piece.get()) {
            case ROOK -> {
                lathe(out, x, y, z, ROOK, 14, sc, turn, light, dark);
                for (int i = 0; i < 4; i++) {
                    float ang = turn + (float) (Math.PI / 2 * i);
                    uprightBox(out, x + (float) Math.cos(ang) * 0.19f * sc, y + 1.12f * sc, z + (float) Math.sin(ang) * 0.19f * sc,
                            0.07f * sc, 0.07f * sc, 0.05f * sc, -ang, light, dark);
                }
            }
            case QUEEN -> {
                lathe(out, x, y, z, QUEEN, 14, sc, turn, light, dark);
                for (int i = 0; i < 8; i++) {
                    float ang = turn + (float) (Math.PI / 4 * i);
                    glowDot(x + (float) Math.cos(ang) * 0.15f * sc, y + 1.3f * sc, z + (float) Math.sin(ang) * 0.15f * sc, 0.035f * sc, color2.get(), a, out);
                }
                glowDot(x, y + 1.42f * sc, z, 0.06f * sc, color2.get(), a, out);
            }
            case KNIGHT -> {
                lathe(out, x, y, z, KNIGHT_BODY, 14, sc, turn, light, dark);
                float fx = (float) -Math.sin(turn), fz = (float) Math.cos(turn); // where the horse looks
                float rx = (float) Math.cos(turn), rz = (float) Math.sin(turn);
                // neck leaning back, head forward, ears
                box(out, x - fx * 0.05f * sc, y + 0.78f * sc, z - fz * 0.05f * sc, fx * 0.25f, 1f, fz * 0.25f, rx, 0, rz, -fx, 0.25f, -fz,
                        0.12f * sc, 0.13f * sc, 0.3f * sc, light, dark);
                box(out, x + fx * 0.12f * sc, y + 1.05f * sc, z + fz * 0.12f * sc, fx, -0.35f, fz, rx, 0, rz, 0, 1, 0,
                        0.11f * sc, 0.11f * sc, 0.2f * sc, light, dark);
                box(out, x - fx * 0.02f * sc, y + 1.2f * sc, z - fz * 0.02f * sc, 0, 1, 0, rx, 0, rz, fx, 0, fz,
                        0.08f * sc, 0.03f * sc, 0.07f * sc, accent, dark);
            }
        }
    }
}

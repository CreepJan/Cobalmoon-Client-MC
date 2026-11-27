/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx.effects;

import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.killfx.KillCanvas;
import dev.cobalmoon.core.killfx.KillEffectBase;
import dev.cobalmoon.core.killfx.KillInstance;
import dev.cobalmoon.core.killfx.KillSnapshot;
import dev.cobalmoon.core.modules.PlayerKillEffects;

/**
 * Extraction Capsule: a capsule drops down behind the replica, opens its hatch, takes the replica in, closes and lifts
 * off with a short trail that fades. Your camera never moves. White and signal red by default.
 */
public final class ExtractionCapsule extends KillEffectBase {
    final ColorSetting color, color2;
    final NumberSetting scale, height, speed, duration, trailLength;
    final BooleanSetting trail;

    /** The capsule's outline from the bottom up: (radius, height) pairs, in blocks at scale 1. */
    static final float[] BAND = {0.6f, 0f, 0.6f, 0.12f};
    static final float[] PROFILE = {0.0f, 0.0f, 0.42f, 0.05f, 0.56f, 0.45f, 0.58f, 1.55f, 0.46f, 2.05f, 0.22f, 2.35f, 0.0f, 2.42f};

    public ExtractionCapsule(PlayerKillEffects.SettingFactory f) {
        super("capsule", f);
        color = color(look, "color", 0xFFE9E9E4);
        color2 = color(look, "color2", 0xFFFF4A3D);
        scale = number(look, "scale", 1, 0.6, 1.5, 0.05);
        trail = bool(look, "trail", true);
        trailLength = number(look, "trail_length", 1, 0.3, 2, 0.1);
        height = number(motion, "height", 14, 6, 30, 1);
        speed = number(motion, "speed", 1, 0.5, 2, 0.1);
        duration = number(motion, "duration", 3, 2, 5, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float d = duration(), sp = speed.get().floatValue();
        float u = Math.min(1f, t / d * sp); // the action runs faster with speed; the rest of the duration is a fade
        float sc = scale.get().floatValue(), h = height.get().floatValue();
        // lands 1.3 blocks behind the player (where it faced from)
        double yaw = Math.toRadians(s.bodyYaw());
        double bx = Math.sin(yaw) * 1.3, bz = -Math.cos(yaw) * 1.3;
        float cx = (float) (s.x() + bx - c.camX()), cz = (float) (s.z() + bz - c.camZ()), ground = (float) (s.y() - c.camY());
        float descend = 1f - easeOut(smooth(0f, 0.28f, u));
        float lift = smooth(0.72f, 1f, u);
        float cy = ground + descend * h + lift * lift * h * 1.2f;
        float door = smooth(0.3f, 0.38f, u) * (1f - smooth(0.6f, 0.68f, u)); // 0 closed, 1 open
        // the replica walks into the hatch and is gone once inside
        float into = smooth(0.4f, 0.6f, u);
        replica(c, s, bx * into, 0, bz * into, 0, 1f - 0.15f * into, 0, fade * (1f - smooth(0.55f, 0.62f, u)), null);
        float a = fade * (1f - smooth(0.92f, 1f, u));
        float facing = (float) yaw + (float) Math.PI;
        c.quads(out -> {
            if (a < 0.01f) return;
            int body = alpha(color.get(), a), dark = alpha(lerp(color.get(), 0xFF000000, 0.4f), a), accent = alpha(color2.get(), a);
            lathe(out, cx, cy, cz, PROFILE, 16, sc, facing, body, dark);
            // a red band and three fins
            lathe(out, cx, cy + 1.5f * sc, cz, BAND, 16, sc, facing, accent, accent);
            for (int i = 0; i < 3; i++) {
                float fa = facing + (float) (Math.PI * 2 * i / 3 + Math.PI / 3);
                float fx = (float) Math.cos(fa), fz = (float) Math.sin(fa);
                uprightBox(out, cx + fx * 0.6f * sc, cy + 0.25f * sc, cz + fz * 0.6f * sc, 0.03f * sc, 0.25f * sc, 0.18f * sc, -fa + (float) Math.PI / 2, accent, accent);
            }
            // the hatch: a dark opening, and the door swinging out on its hinge
            float hx = (float) Math.sin(yaw) * -0.59f * sc, hz = (float) -Math.cos(yaw) * -0.59f * sc;
            if (door > 0.01f) {
                float[] b = {(float) Math.cos(yaw), 0, (float) Math.sin(yaw)};
                quad(out, cx + hx - b[0] * 0.3f * sc, cy + 0.2f * sc, cz + hz - b[2] * 0.3f * sc, cx + hx + b[0] * 0.3f * sc, cy + 0.2f * sc, cz + hz + b[2] * 0.3f * sc,
                        cx + hx + b[0] * 0.3f * sc, cy + 1.95f * sc, cz + hz + b[2] * 0.3f * sc, cx + hx - b[0] * 0.3f * sc, cy + 1.95f * sc, cz + hz - b[2] * 0.3f * sc,
                        alpha(0xFF141414, a), alpha(0xFF141414, a), alpha(0xFF2A2A2A, a), alpha(0xFF2A2A2A, a));
            }
            float swing = door * 1.6f;
            float hingeX = cx + hx + (float) Math.cos(yaw) * 0.3f * sc, hingeZ = cz + hz + (float) Math.sin(yaw) * 0.3f * sc;
            float dirX = (float) Math.cos(yaw + Math.PI + swing), dirZ = (float) Math.sin(yaw + Math.PI + swing);
            uprightBox(out, hingeX + dirX * 0.3f * sc, cy + 1.08f * sc, hingeZ + dirZ * 0.3f * sc, 0.3f * sc, 0.87f * sc, 0.025f * sc,
                    (float) -Math.atan2(dirZ, dirX), body, dark);
            glowDot(cx, cy + 2.45f * sc, cz, 0.06f * sc, color2.get(), a * ((t * 3f) % 1f < 0.5f ? 1f : 0.3f), out);
            // the trail when it lifts off
            if (trail.get() && lift > 0f) {
                int n = 10;
                float len = 3.5f * trailLength.get().floatValue() * sc * Math.min(1f, lift * 3f);
                for (int i = 0; i < n; i++) {
                    float f = i / (float) (n - 1);
                    pts[i * 3] = cx;
                    pts[i * 3 + 1] = cy - f * len;
                    pts[i * 3 + 2] = cz;
                    wid[i] = 0.32f * sc * (1f - 0.7f * f);
                    cols[i] = alpha(lerp(0xFFFFF0C8, color2.get(), f), a * (1f - f) * 0.85f);
                }
                ribbon(n, false, false, out);
            }
        });
    }
}

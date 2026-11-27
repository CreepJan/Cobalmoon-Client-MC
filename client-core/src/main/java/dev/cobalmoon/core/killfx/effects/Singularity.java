/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx.effects;

import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.killfx.KillCanvas;
import dev.cobalmoon.core.killfx.KillEffectBase;
import dev.cobalmoon.core.killfx.KillInstance;
import dev.cobalmoon.core.killfx.KillSnapshot;
import dev.cobalmoon.core.modules.PlayerKillEffects;

/**
 * Singularity: a small dark sphere with a glowing ring forms at the body's centre; a few motes curve into it; the
 * replica shrinks and fades towards it; the sphere contracts and is gone in a soft flash. An abstract shape, nothing
 * pulls real entities or items. Ember orange and near-black by default.
 */
public final class Singularity extends KillEffectBase {
    final ColorSetting color, core;
    final NumberSetting radius, ringSize, curvature, motes, duration;
    public static final int MAX_MOTES = 32;

    public Singularity(PlayerKillEffects.SettingFactory f) {
        super("singularity", f);
        color = color(look, "color", 0xFFFF9B4A);
        core = color(look, "core_color", 0xFF0B0710);
        radius = number(look, "radius", 0.32, 0.15, 0.8, 0.01);
        ringSize = number(look, "ring_size", 1.8, 1.2, 3, 0.05);
        motes = number(look, "motes", 16, 4, MAX_MOTES, 1);
        curvature = number(motion, "curvature", 1, 0, 2, 0.05);
        duration = number(motion, "duration", 2.2, 1.2, 4, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float u = t / duration();
        float pull = smooth(0.15f, 0.7f, u);
        // the replica shrinks towards the sphere (pivot at the body's centre) and fades
        replica(c, s, 0, 0, 0, pull * 90f, 1f - 0.92f * pull, 1f, fade * (1f - smooth(0.5f, 0.72f, u)), null);
        float cx = (float) (s.x() - c.camX()), cy = (float) (s.y() + 1f - c.camY()), cz = (float) (s.z() - c.camZ());
        float form = easeOut(smooth(0f, 0.15f, u)), shrink = 1f - smooth(0.75f, 0.92f, u);
        float r = radius.get().floatValue() * form * shrink, rs = ringSize.get().floatValue();
        int n = Math.max(4, Math.min(MAX_MOTES, motes.intValue()));
        float curve = curvature.get().floatValue();
        c.quads(out -> {
            if (r > 0.005f) {
                faceDisc(out, cx, cy, cz, r * 1.25f, 20, alpha(core.get(), fade * 0.35f), alpha(core.get(), 0));
                faceDisc(out, cx, cy, cz, r, 20, alpha(core.get(), fade), alpha(core.get(), fade * 0.9f));
                // the ring, tilted and turning
                int m = 40;
                float tilt = 0.45f;
                for (int i = 0; i < m; i++) {
                    double a = t * 1.6 + Math.PI * 2 * i / m;
                    float x = (float) Math.cos(a) * r * rs, z = (float) Math.sin(a) * r * rs;
                    pts[i * 3] = cx + x;
                    pts[i * 3 + 1] = cy + z * (float) Math.sin(tilt);
                    pts[i * 3 + 2] = cz + z * (float) Math.cos(tilt);
                    wid[i] = 0.03f * (0.6f + r);
                    cols[i] = alpha(color.get(), fade * (0.55f + 0.45f * (float) Math.sin(a * 2 + t * 3)));
                }
                ribbon(m, true, false, out);
            }
            // motes curving in
            for (int i = 0; i < n; i++) {
                float start = k.random(i * 3) * 0.45f, life = (u - start) / 0.4f;
                if (life <= 0f || life >= 1f) continue;
                double a0 = k.random(i * 3 + 1) * Math.PI * 2;
                float dist = (1.4f + 1.2f * k.random(i * 3 + 2)) * (1f - easeOut(life));
                double a = a0 + curve * 2.4 * life;
                float x = cx + (float) Math.cos(a) * dist, y = cy + (k.random(i * 5 + 4) - 0.5f) * dist * 0.8f, z = cz + (float) Math.sin(a) * dist;
                glowDot(x, y, z, 0.035f, color.get(), fade * Math.min(1f, life * 4f) * (1f - life * 0.5f), out);
            }
            // the soft flash as it closes
            float flash = smooth(0.86f, 0.9f, u) * (1f - smooth(0.9f, 1f, u));
            if (flash > 0.01f) glowDot(cx, cy, cz, radius.get().floatValue() * 1.6f, color.get(), fade * flash, out);
        });
    }
}

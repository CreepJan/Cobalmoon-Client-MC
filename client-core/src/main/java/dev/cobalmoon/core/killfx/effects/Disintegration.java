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
import dev.cobalmoon.core.modules.PlayerKillEffects;

/**
 * Energy Disintegration: the replica fades while its body breaks into small glowing pieces that drift apart, rise and
 * fade, the head and shoulders first. Warm gold and pink by default.
 */
public final class Disintegration extends KillEffectBase {
    final ColorSetting color, color2;
    final EnumSetting<PieceShape> shape;
    final NumberSetting count, size, opacity, spread, rise, duration;

    public Disintegration(PlayerKillEffects.SettingFactory f) {
        super("disintegration", f);
        color = color(look, "color", 0xFFFFD27A);
        color2 = color(look, "color2", 0xFFFF7AB6);
        shape = choice(look, "shape", PieceShape.SQUARE);
        count = number(look, "count", 36, 8, 60, 1);
        size = number(look, "size", 0.07, 0.03, 0.15, 0.005);
        opacity = number(look, "opacity", 0.9, 0.2, 1, 0.05);
        spread = number(motion, "spread", 0.7, 0, 2, 0.05);
        rise = number(motion, "rise", 1.4, 0.4, 3, 0.1);
        duration = number(motion, "duration", 1.8, 0.8, 4, 0.1);
        discSegs = 8;
    }

    @Override public float duration() { return duration.get().floatValue(); }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float d = duration(), u = t / d;
        replica(c, s, 0, 0, 0, 0, 1f, 0, (1f - smooth(0.08f, 0.5f, u)) * fade, null);
        int n = count.intValue();
        float sz = size.get().floatValue(), op = opacity.get().floatValue() * fade, sp = spread.get().floatValue(), up = rise.get().floatValue();
        float ox = (float) (s.x() - c.camX()), oy = (float) (s.y() - c.camY()), oz = (float) (s.z() - c.camZ());
        PieceShape sh = shape.get();
        c.quads(out -> {
            for (int i = 0; i < n; i++) {
                float[] p = bodyPoint(k.random(i * 4), k.random(i * 4 + 1), k.random(i * 4 + 2), s.bodyYaw());
                float start = 0.05f + (1.9f - p[1]) / 1.9f * 0.3f; // the top goes first
                float life = (u - start) / 0.62f;
                if (life <= 0f || life >= 1f) continue;
                float e = easeOut(life);
                double ang = k.random(i * 4 + 3) * Math.PI * 2;
                float x = ox + p[0] * (1f + sp * e) + (float) Math.cos(ang) * sp * 0.4f * e;
                float y = oy + p[1] + up * e;
                float z = oz + p[2] * (1f + sp * e) + (float) Math.sin(ang) * sp * 0.4f * e;
                float a = op * Math.min(1f, life * 6f) * (1f - smooth(0.45f, 1f, life));
                int col = alpha(lerp(color.get(), color2.get(), k.random(i * 7 + 5)), a);
                piece(out, sh, x, y, z, sz * (1f - 0.5f * life), life * 5f + i, col);
            }
        });
    }
}

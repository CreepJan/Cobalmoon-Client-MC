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
 * Absorption Portal: a portal opens on the ground under the replica; two ribbons of light wrap it; it shrinks and sinks
 * into the portal (the ground hides what goes below, as for anything else); the portal closes with a pulse. The real
 * entity never moves. Violet and teal by default.
 */
public final class AbsorptionPortal extends KillEffectBase {
    public enum Shape { CIRCLE, HEXAGON, DIAMOND }

    final EnumSetting<Shape> shape;
    final ColorSetting color, color2;
    final NumberSetting size, thickness, opacity, duration, closeSpeed;

    public AbsorptionPortal(PlayerKillEffects.SettingFactory f) {
        super("portal", f);
        shape = choice(look, "portal_shape", Shape.CIRCLE);
        color = color(look, "color", 0xFF8A4DFF);
        color2 = color(look, "color2", 0xFF2EE6D6);
        size = number(look, "size", 1.1, 0.6, 2, 0.05);
        thickness = number(look, "thickness", 0.05, 0.02, 0.12, 0.005);
        opacity = number(look, "opacity", 0.9, 0.2, 1, 0.05);
        duration = number(motion, "duration", 2.2, 1.2, 4, 0.1);
        closeSpeed = number(motion, "close_speed", 1, 0.5, 2.5, 0.1);
    }

    @Override public float duration() { return duration.get().floatValue(); }

    @Override
    public void draw(KillInstance k, float t, float fade, KillCanvas c) {
        KillSnapshot s = k.snapshot;
        float u = t / duration();
        float closeLen = 0.16f / closeSpeed.get().floatValue(), closeAt = 0.82f - closeLen * 0.5f;
        // the replica: wrapped, then shrinking while it sinks
        float sink = easeOut(smooth(0.3f, 0.8f, u) * 1f);
        float sc = 1f - 0.65f * sink;
        replica(c, s, 0, -1.9f * sink, 0, sink * 200f, sc, 0.9f, fade * (1f - smooth(0.7f, 0.82f, u)), null);
        float ox = (float) (s.x() - c.camX()), oy = (float) (s.y() - c.camY()) + 0.03f, oz = (float) (s.z() - c.camZ());
        float open = easeOut(smooth(0f, 0.18f, u)), close = smooth(closeAt, closeAt + closeLen, u);
        float r = size.get().floatValue() * open * (1f - close), th = thickness.get().floatValue(), op = opacity.get().floatValue() * fade;
        int sides = switch (shape.get()) {
            case CIRCLE -> 40;
            case HEXAGON -> 6;
            case DIAMOND -> 4;
        };
        c.quads(out -> {
            if (r > 0.01f) {
                groundDisc(out, ox, oy, oz, r, sides, alpha(color2.get(), op * 0.55f), alpha(color.get(), op * 0.3f));
                polygon(out, ox, oy + 0.005f, oz, r, sides, false, t * 0.6f, th, alpha(color.get(), op), true);
                // three spiral arms turning inwards
                for (int arm = 0; arm < 3; arm++) {
                    int n = 14;
                    for (int i = 0; i < n; i++) {
                        float f = i / (float) (n - 1);
                        double a = t * 2.2 + arm * Math.PI * 2 / 3 + f * 2.4;
                        pts[i * 3] = ox + (float) Math.cos(a) * r * (1f - f * 0.85f);
                        pts[i * 3 + 1] = oy + 0.01f;
                        pts[i * 3 + 2] = oz + (float) Math.sin(a) * r * (1f - f * 0.85f);
                        wid[i] = th * 0.45f * (1f - f * 0.7f);
                        cols[i] = alpha(color2.get(), op * (1f - f) * 0.9f);
                    }
                    ribbon(n, false, true, out);
                }
            }
            // two ribbons of light wrapping the body, rising then sinking with it
            float wrap = smooth(0.1f, 0.3f, u) * (1f - smooth(0.6f, 0.75f, u));
            if (wrap > 0.01f) {
                for (int rb = 0; rb < 2; rb++) {
                    int n = 28;
                    for (int i = 0; i < n; i++) {
                        float f = i / (float) (n - 1);
                        double a = t * 4.0 + rb * Math.PI + f * Math.PI * 3;
                        float rad = 0.48f * (1f - 0.6f * sink);
                        pts[i * 3] = ox + (float) Math.cos(a) * rad;
                        pts[i * 3 + 1] = oy + (0.1f + f * 1.8f) * sc - 1.9f * sink;
                        pts[i * 3 + 2] = oz + (float) Math.sin(a) * rad;
                        wid[i] = th * 0.5f;
                        cols[i] = alpha(rb == 0 ? color.get() : color2.get(), op * wrap * (float) Math.sin(Math.PI * f));
                    }
                    ribbon(n, false, false, out);
                }
            }
            // the closing pulse
            float pulse = smooth(closeAt + closeLen * 0.7f, closeAt + closeLen * 0.7f + 0.05f, u) * (1f - smooth(closeAt + closeLen, 1f, u));
            if (pulse > 0.01f) {
                float pr = size.get().floatValue() * (0.3f + 0.9f * smooth(closeAt + closeLen * 0.7f, 1f, u));
                polygon(out, ox, oy + 0.02f, oz, pr, sides, false, 0, th * 0.7f, alpha(color2.get(), op * pulse), true);
                glowDot(ox, oy + 0.15f, oz, 0.25f * size.get().floatValue(), color.get(), op * pulse, out);
            }
        });
    }
}

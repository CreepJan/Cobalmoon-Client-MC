/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.atmosphere.ColorGrade;
import dev.cobalmoon.core.glint.GlintRender;

/**
 * Saturation: how intense the game's colours are, 0 % (greyscale) to 200 %, 100 % being normal. It is applied
 * by the same full-screen colour pass as Atmosphere's world colours, after the world, entities and effects are
 * drawn and before the HUD (so text and indicators stay as they are). With both on, the two saturations
 * multiply in that one pass, so nothing is applied twice and neither cancels the other.
 */
public final class Saturation extends Module {
    public static final double MIN = 0, MAX = 200, NORMAL = 100;

    final NumberSetting percent = setting(new NumberSetting("saturation", "cobalmoon.saturation.value", NORMAL, MIN, MAX, 1));

    private static volatile Saturation instance;

    public Saturation() {
        super("saturation", "cobalmoon.module.saturation", "cobalmoon.module.saturation.desc", Category.VISUAL);
        percent.setHidden(true); // drawn by the panel as a slider with a number field
        percent.onChange(v -> ColorGrade.markDirty());
        instance = this;
    }

    public static Saturation module() { return instance; }

    public NumberSetting percentSetting() { return percent; }

    public double percent() { return percent.get(); }

    /** Sets the value in whole percent (the slider and the number field both step by 1 %). */
    public void setPercent(double v) { percent.set((double) Math.round(Math.max(MIN, Math.min(MAX, v)))); }

    /** True while an Iris shader pack runs: the colour pass is then left to the shader pack (see the panel). */
    public static boolean blockedByShaders() { return GlintRender.shaderPackInUse(); }

    /** The multiplier this module adds to the colour pass: 1 when off, blocked or at 100 %. */
    public static float factor() {
        Saturation m = instance;
        if (m == null || !m.isEnabled() || blockedByShaders()) return 1f;
        return (float) (m.percent.get() / NORMAL);
    }

    /** One colour (RGB) with a saturation factor applied the way the shader does it: for the panel preview. */
    public static int apply(int rgb, float saturation) {
        float r = ((rgb >> 16) & 0xFF) / 255f, g = ((rgb >> 8) & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
        float luma = 0.2126f * r + 0.7152f * g + 0.0722f * b;
        r = luma + (r - luma) * saturation;
        g = luma + (g - luma) * saturation;
        b = luma + (b - luma) * saturation;
        return (c(r) << 16) | (c(g) << 8) | c(b);
    }

    private static int c(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }

    @Override
    protected void onEnable() { ColorGrade.markDirty(); }

    @Override
    protected void onDisable() { ColorGrade.markDirty(); }
}

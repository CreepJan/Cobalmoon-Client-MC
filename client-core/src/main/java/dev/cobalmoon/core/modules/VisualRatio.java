/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.NumberSetting;
import net.minecraft.client.Minecraft;

import java.util.Locale;

/**
 * Visual Ratio ("stretched" look): the 3D view is projected with the aspect ratio you choose instead of the
 * window's, and the result fills the window. With a ratio narrower than the window (4:3 on a 16:9 screen) the world,
 * players and your hand look wider; with a wider one they look narrower.
 *
 * <p>Only the projection matrix the game builds for drawing the world and the first-person hand changes (the same
 * matrix also decides which chunks and entities are drawn, so nothing at the edges goes missing). Collisions,
 * hitboxes, reach, aiming (the crosshair stays in the centre), movement and everything sent to the server are
 * untouched; the HUD and menus keep their normal shape. Applies at once, nothing needs restarting.
 */
public final class VisualRatio extends Module {
    public static final double MIN = 1.0, MAX = 2.4;

    private static VisualRatio instance;

    final NumberSetting ratio = setting(new NumberSetting("ratio", "cobalmoon.ratio.ratio", 1.333, MIN, MAX, 0.001));

    public VisualRatio() {
        super("visual_ratio", "cobalmoon.module.visual_ratio", "cobalmoon.module.visual_ratio.desc", Category.VISUAL);
        instance = this;
        ratio.setHidden(true); // shown with presets and a preview in the panel
    }

    public static VisualRatio module() { return instance; }

    public NumberSetting ratioSetting() { return ratio; }

    /** Common ratios for the panel's buttons. */
    public static final double[][] PRESETS = {{4, 3}, {5, 4}, {16, 10}, {16, 9}};

    /** "4:3" when the value is one of the presets, otherwise the number. Tested. */
    public static String label(double r) {
        for (double[] p : PRESETS) {
            if (Math.abs(p[0] / p[1] - r) < 0.006) return (int) p[0] + ":" + (int) p[1];
        }
        return String.format(Locale.ROOT, "%.2f", r);
    }

    /** How much wider (>1) or narrower (<1) things look on a window of {@code windowAspect}. Tested. */
    public static double stretch(double windowAspect, double ratio) {
        return windowAspect / ratio;
    }

    /** True while it changes the picture: on, in a world (menus and the title screen keep their look). */
    public static boolean active() {
        VisualRatio m = instance;
        return m != null && m.isEnabled() && Minecraft.getInstance().level != null;
    }

    /** The aspect for a 3D projection: the chosen ratio while active, otherwise the game's own. */
    public static float aspect(float original) {
        return active() ? (float) instance.ratio.get().doubleValue() : original;
    }

    /** The width to pair with {@code height} so that width / height is the projection aspect. */
    public static float width(float width, float height) {
        return active() && height > 0 ? height * (float) instance.ratio.get().doubleValue() : width;
    }

    public static int width(int width, int height) {
        return active() && height > 0 ? Math.max(1, Math.round(height * (float) instance.ratio.get().doubleValue())) : width;
    }

    /** The window's own aspect, for "no distortion". */
    public static double windowAspect() {
        var w = Minecraft.getInstance().getWindow();
        return w.getHeight() <= 0 ? 16.0 / 9.0 : (double) w.getWidth() / w.getHeight();
    }
}

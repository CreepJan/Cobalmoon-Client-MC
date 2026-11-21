/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;

/**
 * Hurt Cam: the camera shake when you take damage. Only how your own camera is drawn changes: damage, knockback, hurt
 * time, invulnerability, the red hurt tint, damage indicators and what the server knows are untouched.
 *
 * <p>Same idea in 1.21.11 and 26.3 ({@code GameRenderer.bobHurt}, used for the world camera and for your hand): the
 * camera tilts by {@code sin(t⁴·π)·14°} times Minecraft's "Damage Tilt" option, towards the side of the hit (the
 * direction the server sends). While this module is on its intensity replaces that option (which is never written);
 * "classic tilt" always tilts to the same side, as older versions did. The roll while dying is separate.
 *
 * <p>Order with other camera modules: this tilt first, then Minecraft's view bobbing, then FreeLook / Zoom (where you
 * look), then Visual Ratio (the picture's shape). Motion Blur and Replay work on the finished picture, so they simply
 * show the result.
 */
public final class HurtCam extends Module {
    private static HurtCam instance;

    final BooleanSetting disable = setting(new BooleanSetting("disable", "cobalmoon.hurtcam.disable", false));
    final NumberSetting intensity = setting(new NumberSetting("intensity", "cobalmoon.hurtcam.intensity", 1, 0, 2, 0.05));
    final BooleanSetting classic = setting(new BooleanSetting("classic", "cobalmoon.hurtcam.classic", false));
    final BooleanSetting hand = setting(new BooleanSetting("hand", "cobalmoon.hurtcam.hand", true));
    final BooleanSetting deathRoll = setting(new BooleanSetting("death_roll", "cobalmoon.hurtcam.death_roll", true));

    public HurtCam() {
        super("hurt_cam", "cobalmoon.module.hurt_cam", "cobalmoon.module.hurt_cam.desc", Category.VISUAL);
        instance = this;
        disable.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        intensity.setHidden(disable.get());
        classic.setHidden(disable.get());
        hand.setHidden(disable.get());
    }

    public static HurtCam module() { return instance; }

    private static boolean on() {
        HurtCam m = instance;
        return m != null && m.isEnabled();
    }

    /** The tilt strength used instead of Minecraft's "Damage Tilt" option while the module is on. Tested. */
    public static double tilt(double vanilla) {
        if (!on()) return vanilla;
        return instance.disable.get() ? 0 : instance.intensity.get();
    }

    /** The side the camera tilts towards: the hit's direction, or always the same side with classic tilt. Tested. */
    public static float direction(float hurtDir) {
        return on() && instance.classic.get() ? 0f : hurtDir;
    }

    /** Whether your hand shakes with the camera. */
    public static boolean shakeHand() {
        return !on() || (!instance.disable.get() && instance.hand.get());
    }

    /** Whether the camera rolls while you are dying (Minecraft's own animation). */
    public static boolean deathRoll() {
        return !on() || instance.deathRoll.get();
    }
}

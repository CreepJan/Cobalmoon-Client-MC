/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.platform.NativeImage;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.glint.GlintRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Motion Blur: each frame of the world is blended with the previous (already blurred) one, so movement leaves
 * a short trail. It runs as a post effect after the world (and the hand) is drawn and before the HUD, so text,
 * menus and the HUD stay sharp. The weight given to the previous frame depends on how long the frame took, so
 * the trail lasts the same at any frame rate, and it is capped so it never builds up into ghosting. Off (or at
 * 0 %, or with a shader pack) the pass does not run at all.
 */
public final class MotionBlur extends Module {
    /** Post effect id ({@code assets/cobalmoon/post_effect/motion_blur.json}, same file on both versions). */
    public static final Identifier EFFECT = Identifier.fromNamespaceAndPath("cobalmoon", "motion_blur");
    private static final Identifier PARAMS = Identifier.fromNamespaceAndPath("cobalmoon", "textures/effect/blur_params.png");
    /** The longest trail (seconds, how long a past frame takes to fade to about a third) at 100 %. */
    static final double MAX_TRAIL = 0.12;
    /** Never keep more than this of the previous frame: past it, images linger as ghosts. */
    static final float MAX_KEEP = 0.9f;

    final NumberSetting strength = setting(new NumberSetting("strength", "cobalmoon.blur.strength", 35, 0, 100, 1));

    private static volatile MotionBlur instance;
    private static DynamicTexture params;
    private static long lastFrame;
    private static int resetFrames = 2, lastW, lastH;
    private static boolean running;

    public MotionBlur() {
        super("motion_blur", "cobalmoon.module.motion_blur", "cobalmoon.module.motion_blur.desc", Category.VISUAL);
        strength.setHidden(true); // drawn by the panel: slider with a number field
        instance = this;
    }

    public static MotionBlur module() { return instance; }

    public double percent() { return strength.get(); }

    public void setPercent(double v) { strength.set((double) Math.round(Math.max(0, Math.min(100, v)))); }

    /** True while an Iris shader pack runs: the pass is then left off (see the panel). */
    public static boolean blockedByShaders() { return GlintRender.shaderPackInUse(); }

    @Override
    protected void onEnable() { resetFrames = 2; }

    /** Weight of the previous frame for a strength (0..1) and frame time (s). Frame-rate independent. Tested. */
    public static float keep(double strength01, double frameSeconds) {
        if (strength01 <= 0) return 0f;
        double tau = MAX_TRAIL * strength01;
        return (float) Math.min(MAX_KEEP, Math.exp(-Math.max(0.0005, frameSeconds) / tau));
    }

    /**
     * Whether the pass should run this frame; also refreshes its parameter texture. Render thread, once per
     * frame. Any pause (off, 0 %, a resize) starts the next run from a clean frame, so nothing old shows up.
     */
    public static boolean update() {
        MotionBlur m = instance;
        boolean want = m != null && m.isEnabled() && m.strength.get() > 0 && !blockedByShaders();
        long now = System.nanoTime();
        if (!want) {
            running = false;
            resetFrames = 2;
            lastFrame = now;
            return false;
        }
        ensureTexture();
        var win = Minecraft.getInstance().getWindow();
        if (win.getWidth() != lastW || win.getHeight() != lastH) { // a new size: the stored frame is gone
            lastW = win.getWidth();
            lastH = win.getHeight();
            resetFrames = 2;
        }
        double dt = running ? (now - lastFrame) / 1e9 : 1 / 60.0;
        lastFrame = now;
        running = true;
        float k = keep(m.strength.get() / 100.0, dt);
        boolean reset = resetFrames > 0;
        if (reset) resetFrames--;
        if (params != null) {
            params.getPixels().setPixel(0, 0, 0xFF000000 | ((reset ? 255 : 0) << 8) | (Math.round(k * 255) << 16));
            params.upload();
        }
        return true;
    }

    private static void ensureTexture() {
        if (params != null) return;
        NativeImage img = new NativeImage(1, 1, false);
        img.setPixel(0, 0, 0xFF00FF00); // reset until the first update
        params = new DynamicTexture(() -> "Cobalmoon motion blur", img);
        Minecraft.getInstance().getTextureManager().register(PARAMS, params);
    }

    /** About how long a past frame stays visible (to a tenth of its strength), in ms, at 60 fps. Tested. */
    public static double trailMs(double strength01) {
        float k = keep(strength01, 1 / 60.0);
        if (k <= 0) return 0;
        return Math.log(0.1) / Math.log(k) * 1000 / 60.0;
    }

    /** A word for the strength, for the panel. */
    public String describe() {
        double s = strength.get();
        if (s <= 0) return "off";
        if (s < 30) return "subtle";
        if (s < 65) return "moderate";
        return "strong";
    }
}

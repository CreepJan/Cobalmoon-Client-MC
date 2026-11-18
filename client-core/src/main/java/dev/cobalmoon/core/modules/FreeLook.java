/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.compat.Platform;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * FreeLook: while its key is held (or after a press, in toggle mode) the mouse turns only the camera, so you can
 * look around while your character keeps facing where it was. Camera only: the player's rotation (and so
 * movement, reach, attacks and the direction sent to the server) never changes. On release the camera can glide
 * back to where the character looks. Anything that could leave it stuck (a screen opening, leaving the world,
 * turning the module off, a profile switch) ends it at once.
 */
public final class FreeLook extends Module {
    public enum Mode { HOLD, TOGGLE }

    final EnumSetting<Mode> mode = setting(new EnumSetting<>("mode", "cobalmoon.freelook.mode", Mode.HOLD,
            m -> "cobalmoon.freelook.mode." + m.name().toLowerCase(Locale.ROOT)));
    final NumberSetting sensitivity = setting(new NumberSetting("sensitivity", "cobalmoon.freelook.sensitivity", 1, 0.1, 3, 0.05));
    final BooleanSetting thirdPerson = setting(new BooleanSetting("third_person", "cobalmoon.freelook.third_person", true));
    final BooleanSetting smoothReturn = setting(new BooleanSetting("smooth_return", "cobalmoon.freelook.smooth_return", true));
    final NumberSetting returnTime = setting(new NumberSetting("return_time", "cobalmoon.freelook.return_time", 0.25, 0.05, 1, 0.05));
    final BooleanSetting indicator = setting(new BooleanSetting("indicator", "cobalmoon.freelook.indicator", true));

    private enum State { IDLE, ACTIVE, RETURNING }

    private static volatile FreeLook instance;
    private KeyMapping key;
    private State state = State.IDLE;
    private float camYaw, camPitch, fromYaw, fromPitch;
    private long returnStart;
    private CameraType previousCamera;
    private ClientLevel level;

    public FreeLook() {
        super("freelook", "cobalmoon.module.freelook", "cobalmoon.module.freelook.desc", Category.MOVEMENT);
        smoothReturn.onChange(v -> returnTime.setHidden(!v));
        returnTime.setHidden(!smoothReturn.get());
        mode.onChange(v -> stop(false)); // switching modes never leaves it half on
        thirdPerson.onChange(v -> stop(false));
        on(Events.ClientTick.class, e -> tick());
        instance = this;
    }

    public static FreeLook module() { return instance; }

    public void bindKey(KeyMapping k) { key = k; }

    public KeyMapping key() { return key; }

    /** True while the mouse turns the camera instead of the player (shown on screen). */
    public static boolean capturing() {
        FreeLook m = instance;
        return m != null && m.state == State.ACTIVE;
    }

    /** True while the camera is not where the player looks (free, or gliding back). */
    public static boolean overridesCamera() {
        FreeLook m = instance;
        return m != null && m.state != State.IDLE;
    }

    public boolean showsIndicator() { return indicator.get(); }

    public String modeName() { return mode.get().name(); }

    // ---- input -----------------------------------------------------------------------------------------

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) { // joined, left or changed world
            level = mc.level;
            stop(false);
        }
        if (mc.player == null || key == null) return;
        if (Platform.isScreenOpen()) { // a screen takes the mouse: never stay stuck behind it
            if (state != State.IDLE) stop(false);
            while (key.consumeClick()) { /* presses meant for the screen */ }
            return;
        }
        if (mode.get() == Mode.HOLD) {
            while (key.consumeClick()) { /* held state is what counts */ }
            if (key.isDown() && state != State.ACTIVE) start(mc.player);
            else if (!key.isDown() && state == State.ACTIVE) stop(true);
        } else {
            while (key.consumeClick()) {
                if (state == State.ACTIVE) stop(true);
                else start(mc.player);
            }
        }
    }

    private void start(LocalPlayer p) {
        if (state == State.IDLE) {
            camYaw = p.getYRot();
            camPitch = p.getXRot();
            Minecraft mc = Minecraft.getInstance();
            if (thirdPerson.get() && mc.options.getCameraType().isFirstPerson()) {
                previousCamera = mc.options.getCameraType();
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
        }
        state = State.ACTIVE; // from RETURNING too: carry on from where the camera is
    }

    /** Ends free look: gliding back if {@code smooth} and allowed, otherwise at once. */
    void stop(boolean smooth) {
        if (state == State.IDLE) return;
        if (smooth && smoothReturn.get() && Minecraft.getInstance().player != null) {
            fromYaw = camYaw;
            fromPitch = camPitch;
            returnStart = System.nanoTime();
            state = State.RETURNING;
        } else {
            finish();
        }
    }

    private void finish() {
        state = State.IDLE;
        if (previousCamera != null) {
            Minecraft.getInstance().options.setCameraType(previousCamera);
            previousCamera = null;
        }
    }

    @Override
    protected void onDisable() { stop(false); }

    @Override
    protected void onEnable() { stop(false); }

    /** The mouse moved while free: turn the camera only (same scale and pitch limits as turning the player). */
    public static void turn(double dx, double dy) {
        FreeLook m = instance;
        if (m == null) return;
        float s = m.sensitivity.get().floatValue();
        m.camYaw += (float) (dx * 0.15 * s);
        m.camPitch = Math.max(-90f, Math.min(90f, m.camPitch + (float) (dy * 0.15 * s)));
    }

    // ---- camera -------------------------------------------------------------------------------------

    /** The camera's yaw this frame (the player's view yaw passed in), with free look applied. */
    public static float cameraYaw(float playerYaw) {
        FreeLook m = instance;
        if (m == null || m.state == State.IDLE) return playerYaw;
        if (m.state == State.ACTIVE) return m.camYaw;
        return m.glide(m.fromYaw, playerYaw, true);
    }

    public static float cameraPitch(float playerPitch) {
        FreeLook m = instance;
        if (m == null || m.state == State.IDLE) return playerPitch;
        if (m.state == State.ACTIVE) return m.camPitch;
        return m.glide(m.fromPitch, playerPitch, false);
    }

    /** Gliding back: eases from where the camera was to where the player looks now, then hands control back. */
    private float glide(float from, float to, boolean yaw) {
        float t = (System.nanoTime() - returnStart) / (float) (returnTime.get() * 1e9);
        if (t >= 1f) {
            if (!yaw) finish(); // pitch is asked after yaw: the frame still lands exactly on the player
            return to;
        }
        return lerpAngle(from, to, ease(t), yaw);
    }

    /** Smoothstep ease-in-out. Tested. */
    static float ease(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3 - 2 * t);
    }

    /** Interpolates angles; yaw takes the short way round. Tested. */
    static float lerpAngle(float from, float to, float t, boolean wrap) {
        float d = to - from;
        if (wrap) d = ((d % 360f) + 540f) % 360f - 180f;
        return from + d * t;
    }

    // ---- keys -------------------------------------------------------------------------------------------

    /** Other key bindings on the same key (their names), so the panel can warn. */
    public List<String> conflicts() {
        List<String> out = new ArrayList<>();
        if (key == null || key.isUnbound()) return out;
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (k != key && !k.isUnbound() && k.same(key)) out.add(k.getName());
        }
        return out;
    }

    /** Rebinds to a key code from the menu (Escape cancels elsewhere); saved with the game's controls. */
    public void rebind(int keyCode) {
        if (key == null) return;
        key.setKey(Platform.keyboardKey(keyCode));
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
    }

    public void resetKey() { rebind(InputConstants.KEY_LALT); }
}

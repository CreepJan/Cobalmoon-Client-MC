/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;

import java.util.Locale;

/**
 * Player Model: a full-body picture of your own character on the HUD, like a third-person look without moving the
 * camera.
 *
 * <p>It reuses the routine Minecraft uses to draw you in the inventory (1.21.11 {@code renderEntityInInventoryFollowsMouse},
 * 26.3 {@code extractEntityInInventoryFollowsMouse}): your real player, skin (classic or slim, outer layers), armour,
 * held items, and its live pose and animations, which come from the player's own state (walking, sprinting,
 * sneaking, jumping and falling, swimming and gliding, using items, attacking). No extra entity is created; the
 * routine turns the player only while drawing and puts its rotation back. Nothing else changes: camera, skin,
 * equipment, movement, hitboxes and network are untouched.
 */
public final class PlayerModel extends Module {
    public enum Facing { FOLLOW, FIXED }

    private static PlayerModel instance;

    final EnumSetting<Facing> facing = setting(new EnumSetting<>("facing", "cobalmoon.model.facing", Facing.FOLLOW,
            v -> "cobalmoon.model.facing." + v.name().toLowerCase(Locale.ROOT)));
    final NumberSetting angle = setting(new NumberSetting("angle", "cobalmoon.model.angle", 15, -30, 30, 1));
    final NumberSetting modelSize = setting(new NumberSetting("model_size", "cobalmoon.model.size", 30, 15, 80, 1));
    final NumberSetting boxWidth = setting(new NumberSetting("box_width", "cobalmoon.model.box_width", 50, 30, 160, 1));
    final NumberSetting boxHeight = setting(new NumberSetting("box_height", "cobalmoon.model.box_height", 80, 40, 200, 1));
    final BooleanSetting background = setting(new BooleanSetting("background", "cobalmoon.model.background", true));
    final ColorSetting backgroundColor = setting(new ColorSetting("background_color", "cobalmoon.model.background_color", 0x660A1226));
    final BooleanSetting border = setting(new BooleanSetting("border", "cobalmoon.model.border", false));
    final ColorSetting borderColor = setting(new ColorSetting("border_color", "cobalmoon.model.border_color", 0xFF5B86FF));
    final NumberSetting borderWidth = setting(new NumberSetting("border_width", "cobalmoon.model.border_width", 1, 1, 4, 1));

    public PlayerModel() {
        super("player_model", "cobalmoon.module.player_model", "cobalmoon.module.player_model.desc", Category.HUD);
        instance = this;
        facing.onChange(v -> refresh());
        background.onChange(v -> refresh());
        border.onChange(v -> refresh());
        refresh();
        hud(new Element());
    }

    private void refresh() {
        angle.setHidden(facing.get() != Facing.FIXED);
        backgroundColor.setHidden(!background.get());
        borderColor.setHidden(!border.get());
        borderWidth.setHidden(!border.get());
    }

    public static PlayerModel module() { return instance; }

    /**
     * The point the inventory routine should "look at" so the model turns by {@code bodyDeg} and tilts its head by
     * {@code pitchDeg}: that routine turns the body by atan(dx / 40) x 20 degrees and the head by the same for dy.
     * Tested.
     */
    public static float[] lookPoint(float cx, float cy, float bodyDeg, float pitchDeg) {
        double fx = bodyDeg / 20.0, fy = -pitchDeg / 20.0;
        fx = Math.max(-1.5, Math.min(1.5, fx)); // +-30 degrees, the most that routine can turn
        fy = Math.max(-1.5, Math.min(1.5, fy));
        return new float[]{(float) (cx - 40 * Math.tan(fx)), (float) (cy - 40 * Math.tan(fy))};
    }

    private final class Element extends HudElement {
        Element() {
            super("player_model", "cobalmoon.module.player_model", new HudLayout(Anchor.TOP_RIGHT, 6, 30));
        }

        @Override public boolean supportsBackground() { return false; }

        @Override public int width(HudCanvas c, boolean preview) { return boxWidth.intValue(); }

        @Override public int height(HudCanvas c, boolean preview) { return boxHeight.intValue(); }

        @Override
        public void render(HudCanvas c, boolean preview) {
            int w = boxWidth.intValue(), h = boxHeight.intValue();
            if (background.get()) c.fill(0, 0, w, h, backgroundColor.get());
            if (border.get()) {
                int t = borderWidth.intValue(), b = borderColor.get();
                c.fill(0, 0, w, t, b);
                c.fill(0, h - t, w, h, b);
                c.fill(0, t, t, h - t, b);
                c.fill(w - t, t, w, h - t, b);
            }
            var player = Minecraft.getInstance().player;
            if (player == null) {
                String s = Tr.of("cobalmoon.model.no_player");
                c.text(s, Math.max(2, (w - c.textWidth(s)) / 2), h / 2 - 4, 0xFF8291B8, true);
                return;
            }
            float body, pitch;
            if (facing.get() == Facing.FIXED) {
                body = angle.get().floatValue();
                pitch = 0;
            } else { // turn with your head relative to the body, look up and down with the camera
                body = net.minecraft.util.Mth.wrapDegrees(player.getYHeadRot() - player.yBodyRot) * 0.5f;
                pitch = player.getXRot();
            }
            Platform.drawPlayerModel(c, player, 0, 0, w, h, modelSize.intValue(), body, pitch);
        }
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.skin3d.SkinLibrary;
import dev.cobalmoon.core.skin3d.SkinRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Entity;

import java.nio.file.Path;
import java.util.List;

/**
 * 3D Skins: your own character drawn as a 3D model (a Blockbench .bbmodel) instead of Minecraft's player, on your
 * screen only and only in third person. In first person nothing changes (arms, hand, items, animations); other players,
 * mobs, items and screens keep their models; your hitbox, movement, reach and what the server knows are untouched. No
 * data is sent anywhere. When the module is off, no model is chosen or the model fails to load, the normal player is
 * drawn.
 */
public final class Skins3D extends Module {
    private static Skins3D instance;
    private static boolean previewing;

    final StringSetting model = setting(new StringSetting("model", "cobalmoon.skins3d.model", SkinLibrary.BUILTIN_VERITY, 200));
    final NumberSetting scale = setting(new NumberSetting("scale", "cobalmoon.skins3d.scale", 1, 0.25, 3, 0.05));
    final NumberSetting offsetX = setting(new NumberSetting("offset_x", "cobalmoon.skins3d.offset_x", 0, -2, 2, 0.05));
    final NumberSetting offsetY = setting(new NumberSetting("offset_y", "cobalmoon.skins3d.offset_y", 0, -2, 2, 0.05));
    final NumberSetting offsetZ = setting(new NumberSetting("offset_z", "cobalmoon.skins3d.offset_z", 0, -2, 2, 0.05));
    final NumberSetting yaw = setting(new NumberSetting("yaw", "cobalmoon.skins3d.yaw", 0, -180, 180, 5));
    final BooleanSetting pose = setting(new BooleanSetting("pose", "cobalmoon.skins3d.pose", true));
    final BooleanSetting walk = setting(new BooleanSetting("walk", "cobalmoon.skins3d.walk", true));
    final BooleanSetting look = setting(new BooleanSetting("look", "cobalmoon.skins3d.look", true));
    final NumberSetting previewYaw = setting(new NumberSetting("preview_yaw", "cobalmoon.skins3d.preview_yaw", 25, -180, 180, 5));
    final NumberSetting previewZoom = setting(new NumberSetting("preview_zoom", "cobalmoon.skins3d.preview_zoom", 1, 0.5, 2.5, 0.05));

    private final SkinLibrary library;
    private String missing;

    /** Carried on the player's render state: whether this frame draws the 3D model instead of the player. */
    public interface State {
        boolean cobalmoon$skin3d();

        void cobalmoon$setSkin3d(boolean on);
    }

    public Skins3D(Path folder) {
        super("skins_3d", "cobalmoon.module.skins_3d", "cobalmoon.module.skins_3d.desc", Category.VISUAL);
        instance = this;
        library = new SkinLibrary(folder);
        model.onChange(v -> { if (isEnabled()) loadChosen(); });
    }

    public static Skins3D module() { return instance; }

    public SkinLibrary library() { return library; }

    public StringSetting modelSetting() { return model; }

    public List<List<Setting<?>>> fitSettings() {
        return List.of(List.of(scale, offsetX, offsetY, offsetZ, yaw), List.of(pose, walk, look));
    }

    public List<Setting<?>> previewSettings() { return List.of(previewYaw, previewZoom); }

    public float previewYaw() { return previewYaw.get().floatValue(); }

    public float previewZoom() { return previewZoom.get().floatValue(); }

    /** Why the chosen model is not drawn (missing file, invalid model), or null. */
    public String problem() {
        if (missing != null) return missing;
        return library.error();
    }

    @Override
    protected void onEnable() { loadChosen(); }

    @Override
    protected void onDisable() { library.unload(); }

    /** Loads the chosen model (also after a profile change); a model that no longer exists is reported, not drawn. */
    public void loadChosen() {
        String id = model.get();
        if (!library.exists(id)) {
            missing = "missing:" + library.nameOf(id);
            library.unload();
            return;
        }
        missing = null;
        library.load(id);
    }

    /** Resets the placement settings (not the chosen model). */
    public void resetFit() {
        for (List<Setting<?>> l : fitSettings()) for (Setting<?> s : l) s.reset();
    }

    // ---- drawing ------------------------------------------------------------------------------------------------

    /** Whether an entity being prepared for drawing gets the model: you, in third person (or in the menu's preview). */
    public static boolean replaces(Entity e) {
        Skins3D m = instance;
        if (m == null || !m.isEnabled() || m.library.current() == null) return false;
        Minecraft mc = Minecraft.getInstance();
        if (e != mc.player) return false;
        if (previewing) return true;
        return !MobSize.inGui() && !Platform.firstPerson();
    }

    /** Draws the model for a render state marked by {@link #replaces}; false if there is nothing to draw (vanilla then). */
    public static boolean draw(LivingEntityRenderState s, PoseStack pose, SubmitNodeCollector collector, int overlay) {
        Skins3D m = instance;
        SkinLibrary.Loaded l = m == null ? null : m.library.current();
        if (l == null) return false;
        try {
            SkinRenderer.submit(l, pose, collector,
                    new SkinRenderer.Pose(s.bodyRot, s.yRot, s.xRot, s.walkAnimationPos, s.walkAnimationSpeed, s.lightCoords, overlay),
                    new SkinRenderer.Fit(m.scale.get().floatValue(), m.offsetX.get().floatValue(), m.offsetY.get().floatValue(),
                            m.offsetZ.get().floatValue(), m.yaw.get().floatValue(), m.pose.get(), m.walk.get(), m.look.get()));
            return true;
        } catch (RuntimeException e) {
            dev.cobalmoon.core.CobalmoonClient.LOG.warn("3D Skins: drawing the model failed; the normal player is drawn", e);
            m.library.unload();
            return false;
        }
    }

    /** Draws your character in a menu box with the model (the preview). */
    public static void preview(Object canvas, int x0, int y0, int x1, int y1, int size, float bodyDeg) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        previewing = true;
        try {
            Platform.drawPlayerModel(canvas, player, x0, y0, x1, y1, size, bodyDeg, 0f);
        } finally {
            previewing = false;
        }
    }
}

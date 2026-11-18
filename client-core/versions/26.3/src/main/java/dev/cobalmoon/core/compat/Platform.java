/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import dev.cobalmoon.core.editor.HudEditor;
import dev.cobalmoon.core.render.HudLayer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Version glue for Minecraft 26.x. Same signatures exist in every versions/<mc> source set. */
public final class Platform {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("cobalmoon", "main"));

    private Platform() {}

    public static void registerHud(HudLayer.Draw draw) {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("cobalmoon", "hud"),
                (graphics, delta) -> draw.draw(new VersionCanvas(graphics)));
    }

    public static void registerCrosshair(HudLayer.Crosshair crosshair) {
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, vanilla -> (graphics, delta) -> {
            if (!crosshair.draw(new VersionCanvas(graphics))) vanilla.extractRenderState(graphics, delta);
        });
    }

    public static KeyMapping registerKey(String name, int glfwKey) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, glfwKey, CATEGORY));
    }

    /** The open screen, or null. */
    public static net.minecraft.client.gui.screens.Screen screen() {
        return Minecraft.getInstance().gui.screen();
    }

    public static boolean isScreenOpen() {
        return Minecraft.getInstance().gui.screen() != null;
    }

    public static boolean isEditorOpen() {
        return Minecraft.getInstance().gui.screen() instanceof EditorScreen;
    }

    public static boolean firstPerson() {
        return Minecraft.getInstance().options.getCameraType().isFirstPerson();
    }

    /** The open editor, or null. */
    public static HudEditor currentEditor() {
        return Minecraft.getInstance().gui.screen() instanceof EditorScreen s ? s.editor() : null;
    }

    /** Opens a screen (null closes the current one). */
    public static void setScreen(net.minecraft.client.gui.screens.Screen screen) {
        Minecraft.getInstance().gui.setScreen(screen);
    }

    public static void closeScreen() {
        Minecraft.getInstance().gui.setScreen(null);
    }

    public static void openEditor(HudEditor editor) {
        Minecraft.getInstance().gui.setScreen(new EditorScreen(editor));
    }

    /** The lightning bolt entity type (moved to EntityTypes in 26.x). */
    public static net.minecraft.world.entity.EntityType<net.minecraft.world.entity.LightningBolt> lightningBolt() {
        return net.minecraft.world.entity.EntityTypes.LIGHTNING_BOLT;
    }

    /**
     * Block Overlay (26.x): replaces the selection outline from Fabric's "before block outline" event,
     * queueing the geometry on the same submit queue vanilla uses for its own outline (depth-tested).
     */
    public static void registerBlockOverlay() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((ctx, outline) -> {
            var m = dev.cobalmoon.core.modules.BlockOverlay.get();
            if (m == null) return true; // vanilla outline
            var cam = ctx.levelState().cameraRenderState.pos;
            var pos = outline.pos();
            double ox = pos.getX() - cam.x, oy = pos.getY() - cam.y, oz = pos.getZ() - cam.z;
            var shape = outline.shape();
            var collector = ctx.submitNodeCollector();
            var pose = ctx.poseStack();
            if (m.drawsFill()) {
                int c = m.fillArgb();
                collector.submitCustomGeometry(pose, net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads(),
                        (p, vc) -> dev.cobalmoon.core.modules.BlockOverlay.drawFill(p, vc, shape, ox, oy, oz, c));
            }
            if (m.drawsOutline()) {
                int c = m.outlineArgb();
                float w = m.thickness();
                var type = m.translucentOutline() ? net.minecraft.client.renderer.rendertype.RenderTypes.linesTranslucent()
                        : net.minecraft.client.renderer.rendertype.RenderTypes.lines();
                collector.submitCustomGeometry(pose, type, (p, vc) -> dev.cobalmoon.core.modules.BlockOverlay.drawOutline(p, vc, shape, ox, oy, oz, c, w));
            }
            return false; // ours replaces vanilla's: never two outlines
        });
    }

    /** Target Ring: drawn with the level's other geometry (depth-tested, so walls hide it). */
    public static void registerTargetRing() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.TargetRing.module();
            if (m == null || !m.isEnabled()) return;
            var cam = ctx.levelState().cameraRenderState.pos;
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads(),
                    (p, vc) -> m.draw(p, vc, cam));
        });
    }

    /** Hitbox: outlines with the level's other geometry (depth-tested, so walls hide them). */
    public static void registerHitbox() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.Hitbox.get();
            if (m == null) return;
            var cam = ctx.levelState().cameraRenderState.pos;
            boolean fp = firstPerson();
            var type = m.translucent() ? net.minecraft.client.renderer.rendertype.RenderTypes.linesTranslucent()
                    : net.minecraft.client.renderer.rendertype.RenderTypes.lines();
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), type, (p, vc) -> m.draw(p, vc, cam, fp));
        });
    }

    /** Damage Numbers: hands over this frame's camera (position, view rotation, projection) to place the numbers. */
    public static void registerDamageNumbers() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.DamageNumbers.module();
            if (m == null || !m.isEnabled()) return;
            var cs = ctx.levelState().cameraRenderState;
            if (cs.viewRotationMatrix != null && cs.projectionMatrix != null) {
                dev.cobalmoon.core.modules.DamageNumbers.captureCamera(cs.pos, cs.viewRotationMatrix, cs.projectionMatrix);
            }
        });
    }

    /** The spawn egg of an entity type (its icon), or an empty stack if it has none. */
    public static net.minecraft.world.item.ItemStack spawnEgg(net.minecraft.world.entity.EntityType<?> type) {
        return net.minecraft.world.item.SpawnEggItem.byId(type).map(h -> new net.minecraft.world.item.ItemStack(h.value()))
                .orElse(net.minecraft.world.item.ItemStack.EMPTY);
    }

    /** A keyboard key from the code a key event carries (SDL scancode on 26.x, GLFW key on 1.21.11). */
    public static com.mojang.blaze3d.platform.InputConstants.Key keyboardKey(int code) {
        return com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD.getOrCreate(code);
    }
}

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

    /** Re-lays out the GUI after the GUI scale changed. */
    public static void resizeGui() {
        Minecraft.getInstance().resizeGui();
    }

    /** Whether the HUD is hidden (F1). */
    public static boolean hudHidden() {
        return Minecraft.getInstance().gui.hud.isHidden();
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

    /** Player kill effects: drawn with the level's geometry (depth-tested, so walls hide them); nothing when none runs. */
    public static void registerPlayerKillEffects() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.PlayerKillEffects.module();
            if (m == null || !m.isEnabled() || !m.busy()) return;
            var cam = ctx.levelState().cameraRenderState.pos;
            m.draw(new dev.cobalmoon.core.killfx.CollectorCanvas(ctx.submitNodeCollector(), ctx.poseStack(), cam.x, cam.y, cam.z));
        });
    }

    /** Shows a line in the chat, only on this screen (as the game shows a system message). */
    public static void showChat(net.minecraft.network.chat.Component line) {
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(line);
    }

    /** Light (block and sky, packed as the renderers use it) at a position of the level, for things drawn there. */
    public static int lightAt(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.BlockPos pos) {
        return net.minecraft.util.LightCoordsUtil.getLightCoords(level, pos);
    }

    /** Target Effects: with the level's other geometry (depth-tested, so walls hide it); nothing when there is no target. */
    public static void registerTargetEffects() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.TargetEffects.module();
            if (m == null || !m.isEnabled() || !m.busy()) return;
            var cam = ctx.levelState().cameraRenderState.pos;
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads(),
                    (p, vc) -> m.draw(p, vc, cam));
        });
    }

    /** Trails: your trail, with the level's other geometry (depth-tested, so walls hide it). */
    public static void registerTrails() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.Trails.module();
            if (m == null || !m.isEnabled()) return;
            var cam = ctx.levelState().cameraRenderState.pos;
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads(),
                    (p, vc) -> m.draw(p, vc, cam));
        });
    }

    /** Landing FX: the landing waves, with the level's other geometry (depth-tested, so walls hide them). */
    public static void registerLandingFx() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.LandingFx.module();
            if (m == null || !m.isEnabled() || m.activeWaves() == 0) return;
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
            if (m.drawsFill()) {
                ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads(),
                        (p, vc) -> m.drawFills(p, vc, cam, fp));
            }
            if (m.drawsLines()) {
                var type = m.translucent() ? net.minecraft.client.renderer.rendertype.RenderTypes.linesTranslucent()
                        : net.minecraft.client.renderer.rendertype.RenderTypes.lines();
                ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), type, (p, vc) -> m.drawLines(p, vc, cam, fp));
            }
        });
    }

    /** The camera's forward and up directions (unit vectors) into {@code out}[0..5]. */
    public static void cameraAxes(double[] out) {
        var c = mainCamera();
        var f = c.forwardVector();
        var u = c.upVector();
        out[0] = f.x(); out[1] = f.y(); out[2] = f.z();
        out[3] = u.x(); out[4] = u.y(); out[5] = u.z();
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

    /** Scoreboard: vanilla's sidebar is drawn only while Cobalmoon's scoreboard module is off. */
    public static void registerScoreboard() {
        HudElementRegistry.replaceElement(VanillaHudElements.SCOREBOARD, vanilla -> (graphics, delta) -> {
            if (!dev.cobalmoon.core.modules.ScoreboardModule.hidesVanilla()) vanilla.extractRenderState(graphics, delta);
        });
    }

    /** The sidebar slot for a team's colour (vanilla shows that objective to the team first), or null. */
    public static net.minecraft.world.scores.DisplaySlot teamSidebarSlot(net.minecraft.world.scores.PlayerTeam team) {
        return team.getColor().map(net.minecraft.world.scores.TeamColor::displaySlot).orElse(null);
    }

    private static org.lwjgl.sdl.SDL_DialogFileCallback pickerCallback;

    /**
     * Asks for a sound file with SDL's file picker (26.x moved from GLFW to SDL). Must start on the game thread;
     * the answer comes back on it too. Null when cancelled.
     */
    public static void pickAudioFile(String title, String filterName, java.util.function.Consumer<String> done) {
        if (pickerCallback != null) return; // one picker at a time
        var filters = org.lwjgl.sdl.SDL_DialogFileFilter.malloc(1);
        java.nio.ByteBuffer name = org.lwjgl.system.MemoryUtil.memUTF8(filterName), pattern = org.lwjgl.system.MemoryUtil.memUTF8("mp3;ogg;wav");
        filters.get(0).name(name).pattern(pattern);
        pickerCallback = org.lwjgl.sdl.SDL_DialogFileCallback.create((userdata, list, filter) -> {
            String picked = null;
            if (list != 0) {
                long first = org.lwjgl.system.MemoryUtil.memGetAddress(list);
                if (first != 0) picked = org.lwjgl.system.MemoryUtil.memUTF8(first);
            }
            String result = picked;
            Minecraft.getInstance().execute(() -> {
                done.accept(result);
                if (pickerCallback != null) pickerCallback.free();
                pickerCallback = null;
                filters.free();
                org.lwjgl.system.MemoryUtil.memFree(name);
                org.lwjgl.system.MemoryUtil.memFree(pattern);
            });
        });
        org.lwjgl.sdl.SDLDialog.SDL_ShowOpenFileDialog(pickerCallback, 0L, 0L, filters, (CharSequence) null, false);
    }

    /** Opens a folder in the system's file manager. */
    public static void openFolder(java.nio.file.Path dir) {
        org.lwjgl.sdl.SDLMisc.SDL_OpenURL(dir.toUri().toString());
    }

    /** Chat Macros: adds a sent line to the chat box history (arrow up), as the chat box does. */
    public static void addRecentChat(String text) {
        Minecraft.getInstance().gui.hud.getChat().addRecentChat(text);
    }

    /** A short local message above the hotbar (never sent anywhere). */
    public static void overlayMessage(net.minecraft.network.chat.Component message) {
        Minecraft.getInstance().gui.hud.setOverlayMessage(message, false);
    }

    /** Mouse Tweaks: one ordinary inventory click (pick up / place with a button, or a shift-click), as the screen sends it. */
    public static void containerClick(int containerId, int slotId, int button, boolean quickMove) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.gameMode == null || mc.player == null) return;
        mc.gameMode.handleContainerInput(containerId, slotId, button,
                quickMove ? net.minecraft.world.inventory.ContainerInput.QUICK_MOVE : net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
    }

    /** Cobalmoon tooltip pictures (shulker contents, food values): the part Minecraft draws inside a tooltip. */
    public static void registerTooltipPictures() {
        PictureTooltipComponent.register();
    }

    /** Whether the keyboard key bound to {@code key} is physically held (also inside screens, where key bindings pause). */
    /** Adds a widget (drawn and clickable) to a screen that has just been set up. */
    public static void addWidget(net.minecraft.client.gui.screens.Screen screen, net.minecraft.client.gui.components.AbstractWidget w) {
        net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(w);
    }

    /** 3D Skins: the system's file picker for .bbmodel files; {@code done} gets the path, or null if cancelled. */
    public static void pickModelFile(String title, String filterName, java.util.function.Consumer<String> done) {
        if (pickerCallback != null) return; // one picker at a time
        var filters = org.lwjgl.sdl.SDL_DialogFileFilter.malloc(1);
        java.nio.ByteBuffer name = org.lwjgl.system.MemoryUtil.memUTF8(filterName), pattern = org.lwjgl.system.MemoryUtil.memUTF8("bbmodel");
        filters.get(0).name(name).pattern(pattern);
        pickerCallback = org.lwjgl.sdl.SDL_DialogFileCallback.create((userdata, list, filter) -> {
            String picked = null;
            if (list != 0) {
                long first = org.lwjgl.system.MemoryUtil.memGetAddress(list);
                if (first != 0) picked = org.lwjgl.system.MemoryUtil.memUTF8(first);
            }
            String result = picked;
            Minecraft.getInstance().execute(() -> {
                done.accept(result);
                if (pickerCallback != null) pickerCallback.free();
                pickerCallback = null;
                filters.free();
                org.lwjgl.system.MemoryUtil.memFree(name);
                org.lwjgl.system.MemoryUtil.memFree(pattern);
            });
        });
        org.lwjgl.sdl.SDLDialog.SDL_ShowOpenFileDialog(pickerCallback, 0L, 0L, filters, (CharSequence) null, false);
    }

    /** 3D Skins: how a model's texture is drawn (cut-out, both sides, entity lighting). */
    public static net.minecraft.client.renderer.rendertype.RenderType modelRenderType(net.minecraft.resources.Identifier texture) {
        return net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(texture);
    }

    /** Inventory Tweaks: puts the (free) cursor at (x, y) in window pixels. */
    public static void moveCursor(double x, double y) {
        com.mojang.blaze3d.platform.InputConstants.releaseMouse(net.minecraft.client.Minecraft.getInstance().getWindow(), x, y);
    }

    /** Whether a keyboard key (by the code key events carry) is held right now. */
    public static boolean isKeyDown(int code) {
        return code >= 0 && com.mojang.blaze3d.platform.InputConstants.isKeyDown(code);
    }

    /** Whether F3 (Minecraft's debug key) is held right now. */
    public static boolean isF3Down() {
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_F3);
    }

    public static boolean isPhysicalKeyDown(net.minecraft.client.KeyMapping key) {
        int code = dev.cobalmoon.core.modules.ShulkerTooltips.keyCode(key);
        if (code < 0 || key.saveString().startsWith("key.mouse")) return false;
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(code);
    }

    /** The game's main camera (renamed between versions). */
    public static net.minecraft.client.Camera mainCamera() {
        return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
    }

    /**
     * Player Model: draws {@code entity} in the box (x0, y0)-(x1, y1) of the canvas with Minecraft's inventory routine,
     * turned by {@code bodyDeg} with the head tilted by {@code pitchDeg}. That routine draws in screen coordinates, so
     * the box is converted from the canvas's current position and scale first.
     */
    public static void drawPlayerModel(Object canvas, net.minecraft.world.entity.LivingEntity entity, int x0, int y0, int x1, int y1,
                                       int size, float bodyDeg, float pitchDeg) {
        if (!(canvas instanceof VersionCanvas vc)) return;
        var g = vc.graphics();
        org.joml.Vector2f a = g.pose().transformPosition(new org.joml.Vector2f(x0, y0));
        org.joml.Vector2f b = g.pose().transformPosition(new org.joml.Vector2f(x1, y1));
        float k = (b.x - a.x) / Math.max(1, x1 - x0);
        int ax0 = Math.round(a.x), ay0 = Math.round(a.y), ax1 = Math.round(b.x), ay1 = Math.round(b.y);
        float[] look = dev.cobalmoon.core.modules.PlayerModel.lookPoint((ax0 + ax1) / 2f, (ay0 + ay1) / 2f, bodyDeg, pitchDeg);
        net.minecraft.client.gui.screens.inventory.InventoryScreen.extractEntityInInventoryFollowsMouse(g, ax0, ay0, ax1, ay1,
                Math.max(1, Math.round(size * k)), 0.0625f, look[0], look[1], entity);
    }

    /** Health Indicators: this frame's camera, from the level render event. */
    public static void registerHealthIndicators() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var cs = ctx.levelState().cameraRenderState;
            if (cs.viewRotationMatrix != null && cs.projectionMatrix != null) {
                dev.cobalmoon.core.modules.HealthIndicators.captureCamera(cs.pos, cs.viewRotationMatrix, cs.projectionMatrix);
                dev.cobalmoon.core.render.WorldCamera.capture(cs.pos, cs.viewRotationMatrix, cs.projectionMatrix);
            }
        });
    }

    /** Waypoints: the light beams, with the level's other geometry. */
    public static void registerWaypoints() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var m = dev.cobalmoon.core.modules.Waypoints.module();
            if (m == null || !m.isEnabled()) return;
            var cam = ctx.levelState().cameraRenderState.pos;
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads(),
                    (p, vc) -> m.drawBeams(p, vc, cam));
        });
    }

    /** The render target the game draws its picture into (Replay Mod copies frames from it). */
    public static com.mojang.blaze3d.pipeline.RenderTarget mainRenderTarget() {
        return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
    }

    private static com.mojang.renderpearl.api.pipeline.RenderPipeline glowPipeline;

    /**
     * Glow Outline (26.x): textured silhouettes in the outline colour, moved in screen space by the shader and put
     * behind everything at a fixed depth per ring (reverse-Z here: smaller is farther, so a ring must be strictly
     * nearer to win a pixel and copies of one ring never stack).
     */
    public static com.mojang.renderpearl.api.pipeline.RenderPipeline glowPipeline() {
        if (glowPipeline == null) {
            glowPipeline = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
                    .withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "pipeline/glow_outline"))
                    .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.GLOBALS)
                    .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.PROJECTION)
                    .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.DYNAMIC_TRANSFORMS)
                    .withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/glow_outline"))
                    .withFragmentShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/glow_outline"))
                    .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER0_SAMPLER1)
                    .withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY)
                    .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
                    .withCull(false)
                    .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT))
                    .withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN, true))
                    .build();
        }
        return glowPipeline;
    }

    private static com.mojang.renderpearl.api.pipeline.RenderPipeline skyPipeline, skyPipelineBlend;

    /**
     * Custom Skies (26.x): the procedural sky layers, set up like vanilla's sun (globals, projection and transforms,
     * light added onto the sky) but with Cobalmoon's own shader and no texture. Both sides drawn.
     */
    public static com.mojang.renderpearl.api.pipeline.RenderPipeline skyPipeline() {
        if (skyPipeline == null) skyPipeline = buildSkyPipeline(false);
        return skyPipeline;
    }

    /** The same, blended over the sky instead of added (it can darken: the disc of an eclipse). */
    public static com.mojang.renderpearl.api.pipeline.RenderPipeline skyPipelineBlend() {
        if (skyPipelineBlend == null) skyPipelineBlend = buildSkyPipeline(true);
        return skyPipelineBlend;
    }

    private static com.mojang.renderpearl.api.pipeline.RenderPipeline buildSkyPipeline(boolean blend) {
        {
            return com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
                    .withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "pipeline/sky_procedural" + (blend ? "_blend" : "")))
                    .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.GLOBALS)
                    .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.PROJECTION)
                    .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.DYNAMIC_TRANSFORMS)
                    .withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/sky_procedural"))
                    .withFragmentShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/sky_procedural"))
                    .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(blend ? com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT : com.mojang.renderpearl.api.pipeline.BlendFunction.OVERLAY))
                    .withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX)
                    .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
                    .withCull(false)
                    .build();
        }
    }

    /** Floating Lyrics (26.x): the lines with the level's text, depth-tested (walls hide them). */
    public static void registerLyrics() {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            if (!dev.cobalmoon.core.modules.ExtraHudModules.Music.lyricsActive()) return;
            var cam = ctx.levelState().cameraRenderState.pos;
            var collector = ctx.submitNodeCollector();
            dev.cobalmoon.core.modules.ExtraHudModules.Music.renderLyrics((pose, text, x, y, argb, shadow, bg, outline) ->
                    collector.submitText(pose, x, y, net.minecraft.network.chat.Component.literal(text).getVisualOrderText(), shadow,
                            net.minecraft.client.gui.Font.DisplayMode.NORMAL, 0xF000F0, argb, bg, outline), ctx.poseStack(), cam);
        });
    }

    /** The system's file picker for one kind of file ({@code ext} without the dot); {@code done} gets the path or null. */
    public static void pickFile(String title, String filterName, String ext, java.util.function.Consumer<String> done) {
        if (pickerCallback != null) return; // one picker at a time
        var filters = org.lwjgl.sdl.SDL_DialogFileFilter.malloc(1);
        java.nio.ByteBuffer name = org.lwjgl.system.MemoryUtil.memUTF8(filterName), pattern = org.lwjgl.system.MemoryUtil.memUTF8(ext);
        filters.get(0).name(name).pattern(pattern);
        pickerCallback = org.lwjgl.sdl.SDL_DialogFileCallback.create((userdata, list, filter) -> {
            String picked = null;
            if (list != 0) {
                long first = org.lwjgl.system.MemoryUtil.memGetAddress(list);
                if (first != 0) picked = org.lwjgl.system.MemoryUtil.memUTF8(first);
            }
            String result = picked;
            Minecraft.getInstance().execute(() -> {
                done.accept(result);
                if (pickerCallback != null) pickerCallback.free();
                pickerCallback = null;
                filters.free();
                org.lwjgl.system.MemoryUtil.memFree(name);
                org.lwjgl.system.MemoryUtil.memFree(pattern);
            });
        });
        org.lwjgl.sdl.SDLDialog.SDL_ShowOpenFileDialog(pickerCallback, 0L, 0L, filters, (CharSequence) null, false);
    }
}

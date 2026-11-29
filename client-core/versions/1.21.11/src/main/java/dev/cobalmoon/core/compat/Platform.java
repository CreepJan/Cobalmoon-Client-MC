/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import dev.cobalmoon.core.editor.HudEditor;
import dev.cobalmoon.core.render.HudLayer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Version glue for Minecraft 1.21.11. Same signatures exist in every versions/<mc> source set. */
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
            if (!crosshair.draw(new VersionCanvas(graphics))) vanilla.render(graphics, delta);
        });
    }

    public static KeyMapping registerKey(String name, int glfwKey) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping(name, glfwKey, CATEGORY));
    }

    /** The open screen, or null. */
    public static net.minecraft.client.gui.screens.Screen screen() {
        return Minecraft.getInstance().screen;
    }

    public static boolean isScreenOpen() {
        return Minecraft.getInstance().screen != null;
    }

    public static boolean isEditorOpen() {
        return Minecraft.getInstance().screen instanceof EditorScreen;
    }

    /** Re-lays out the GUI after the GUI scale changed. */
    public static void resizeGui() {
        Minecraft.getInstance().resizeDisplay();
    }

    /** Whether the HUD is hidden (F1). */
    public static boolean hudHidden() {
        return Minecraft.getInstance().options.hideGui;
    }

    public static boolean firstPerson() {
        return Minecraft.getInstance().options.getCameraType().isFirstPerson();
    }

    /** The open editor, or null. */
    public static HudEditor currentEditor() {
        return Minecraft.getInstance().screen instanceof EditorScreen s ? s.editor() : null;
    }

    /** Opens a screen (null closes the current one). */
    public static void setScreen(net.minecraft.client.gui.screens.Screen screen) {
        Minecraft.getInstance().setScreen(screen);
    }

    public static void closeScreen() {
        Minecraft.getInstance().setScreen(null);
    }

    public static void openEditor(HudEditor editor) {
        Minecraft.getInstance().setScreen(new EditorScreen(editor));
    }

    /** The lightning bolt entity type (moved to EntityTypes in 26.x). */
    public static net.minecraft.world.entity.EntityType<net.minecraft.world.entity.LightningBolt> lightningBolt() {
        return net.minecraft.world.entity.EntityType.LIGHTNING_BOLT;
    }

    /**
     * Block Overlay (1.21.11): replaces the selection outline from Fabric's "before block outline" event,
     * drawing into the same immediate buffers vanilla uses for its own outline (depth-tested).
     */
    public static void registerBlockOverlay() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.BEFORE_BLOCK_OUTLINE.register((ctx, outline) -> {
            var m = dev.cobalmoon.core.modules.BlockOverlay.get();
            if (m == null || ctx.consumers() == null) return true; // vanilla outline
            var cam = ctx.worldState().cameraRenderState.pos;
            var pos = outline.pos();
            double ox = pos.getX() - cam.x, oy = pos.getY() - cam.y, oz = pos.getZ() - cam.z;
            var shape = outline.shape();
            var pose = ctx.matrices().last();
            if (m.drawsFill()) {
                dev.cobalmoon.core.modules.BlockOverlay.drawFill(pose, ctx.consumers().getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()),
                        shape, ox, oy, oz, m.fillArgb());
            }
            if (m.drawsOutline()) {
                var type = m.translucentOutline() ? net.minecraft.client.renderer.rendertype.RenderTypes.linesTranslucent()
                        : net.minecraft.client.renderer.rendertype.RenderTypes.lines();
                dev.cobalmoon.core.modules.BlockOverlay.drawOutline(pose, ctx.consumers().getBuffer(type), shape, ox, oy, oz, m.outlineArgb(), m.thickness());
            }
            return false; // ours replaces vanilla's: never two outlines
        });
    }

    /** Target Ring: drawn after the entities (depth-tested, so walls hide it). */
    public static void registerTargetRing() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            var m = dev.cobalmoon.core.modules.TargetRing.module();
            if (m == null || !m.isEnabled() || ctx.consumers() == null) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            m.draw(ctx.matrices().last(), ctx.consumers().getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()), cam);
        });
    }

    /** Player kill effects: drawn with the level's geometry (depth-tested, so walls hide them); nothing when none runs. */
    public static void registerPlayerKillEffects() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            var m = dev.cobalmoon.core.modules.PlayerKillEffects.module();
            if (m == null || !m.isEnabled() || !m.busy()) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            m.draw(new dev.cobalmoon.core.killfx.CollectorCanvas(ctx.commandQueue(), ctx.matrices(), cam.x, cam.y, cam.z));
        });
    }

    /** Shows a line in the chat, only on this screen (as the game shows a system message). */
    public static void showChat(net.minecraft.network.chat.Component line) {
        Minecraft.getInstance().gui.getChat().addMessage(line);
    }

    /** Light (block and sky, packed as the renderers use it) at a position of the level, for things drawn there. */
    public static int lightAt(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.BlockPos pos) {
        return net.minecraft.client.renderer.LevelRenderer.getLightColor(level, pos);
    }

    /** Target Effects: drawn after the entities (depth-tested, so walls hide it); nothing when there is no target. */
    public static void registerTargetEffects() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            var m = dev.cobalmoon.core.modules.TargetEffects.module();
            if (m == null || !m.isEnabled() || !m.busy() || ctx.consumers() == null) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            m.draw(ctx.matrices().last(), ctx.consumers().getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()), cam);
        });
    }

    /** Trails: your trail, drawn after the entities (depth-tested, so walls hide it). */
    public static void registerTrails() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            var m = dev.cobalmoon.core.modules.Trails.module();
            if (m == null || !m.isEnabled() || ctx.consumers() == null) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            m.draw(ctx.matrices().last(), ctx.consumers().getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()), cam);
        });
    }

    /** Waypoints: the light beams, drawn after the entities. */
    public static void registerWaypoints() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            var m = dev.cobalmoon.core.modules.Waypoints.module();
            if (m == null || !m.isEnabled() || ctx.consumers() == null) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            m.drawBeams(ctx.matrices().last(), ctx.consumers().getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()), cam);
        });
    }

    /** Landing FX: the landing waves, drawn after the entities (depth-tested, so walls hide them). */
    public static void registerLandingFx() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            var m = dev.cobalmoon.core.modules.LandingFx.module();
            if (m == null || !m.isEnabled() || m.activeWaves() == 0 || ctx.consumers() == null) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            m.draw(ctx.matrices().last(), ctx.consumers().getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()), cam);
        });
    }

    /** Hitbox: outlines drawn after the entities (depth-tested, so walls hide them). */
    public static void registerHitbox() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            var m = dev.cobalmoon.core.modules.Hitbox.get();
            if (m == null || ctx.consumers() == null) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            boolean fp = firstPerson();
            if (m.drawsFill()) {
                m.drawFills(ctx.matrices().last(), ctx.consumers().getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()), cam, fp);
            }
            if (m.drawsLines()) {
                var type = m.translucent() ? net.minecraft.client.renderer.rendertype.RenderTypes.linesTranslucent()
                        : net.minecraft.client.renderer.rendertype.RenderTypes.lines();
                m.drawLines(ctx.matrices().last(), ctx.consumers().getBuffer(type), cam, fp);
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

    /** Damage Numbers: on 1.21.11 the camera is captured by {@code DamageCameraMixin} (no render event carries it). */
    public static void registerDamageNumbers() {}

    /** The spawn egg of an entity type (its icon), or an empty stack if it has none. */
    public static net.minecraft.world.item.ItemStack spawnEgg(net.minecraft.world.entity.EntityType<?> type) {
        var egg = net.minecraft.world.item.SpawnEggItem.byId(type);
        return egg == null ? net.minecraft.world.item.ItemStack.EMPTY : new net.minecraft.world.item.ItemStack(egg);
    }

    /** A keyboard key from the code a key event carries (SDL scancode on 26.x, GLFW key on 1.21.11). */
    public static com.mojang.blaze3d.platform.InputConstants.Key keyboardKey(int code) {
        return com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(code);
    }

    /** Scoreboard: vanilla's sidebar is drawn only while Cobalmoon's scoreboard module is off. */
    public static void registerScoreboard() {
        HudElementRegistry.replaceElement(VanillaHudElements.SCOREBOARD, vanilla -> (graphics, delta) -> {
            if (!dev.cobalmoon.core.modules.ScoreboardModule.hidesVanilla()) vanilla.render(graphics, delta);
        });
    }

    /** The sidebar slot for a team's colour (vanilla shows that objective to the team first), or null. */
    public static net.minecraft.world.scores.DisplaySlot teamSidebarSlot(net.minecraft.world.scores.PlayerTeam team) {
        return net.minecraft.world.scores.DisplaySlot.teamColorToSlot(team.getColor());
    }

    /** Asks for a sound file with the system's file picker (tinyfd, off the game thread); null when cancelled. */
    public static void pickAudioFile(String title, String filterName, java.util.function.Consumer<String> done) {
        Thread t = new Thread(() -> {
            String path = null;
            try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(3);
                filters.put(stack.UTF8("*.mp3")).put(stack.UTF8("*.ogg")).put(stack.UTF8("*.wav")).flip();
                path = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(title, "", filters, filterName, false);
            } catch (Throwable e) {
                dev.cobalmoon.core.CobalmoonClient.LOG.warn("File picker failed", e);
            }
            String picked = path;
            Minecraft.getInstance().execute(() -> done.accept(picked));
        }, "Cobalmoon file picker");
        t.setDaemon(true);
        t.start();
    }

    /** Opens a folder in the system's file manager. */
    public static void openFolder(java.nio.file.Path dir) {
        net.minecraft.util.Util.getPlatform().openPath(dir);
    }

    /** Chat Macros: adds a sent line to the chat box history (arrow up), as the chat box does. */
    public static void addRecentChat(String text) {
        Minecraft.getInstance().gui.getChat().addRecentChat(text);
    }

    /** A short local message above the hotbar (never sent anywhere). */
    public static void overlayMessage(net.minecraft.network.chat.Component message) {
        Minecraft.getInstance().gui.setOverlayMessage(message, false);
    }

    /** Mouse Tweaks: one ordinary inventory click (pick up / place with a button, or a shift-click), as the screen sends it. */
    public static void containerClick(int containerId, int slotId, int button, boolean quickMove) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.gameMode == null || mc.player == null) return;
        mc.gameMode.handleInventoryMouseClick(containerId, slotId, button,
                quickMove ? net.minecraft.world.inventory.ClickType.QUICK_MOVE : net.minecraft.world.inventory.ClickType.PICKUP, mc.player);
    }

    /** Cobalmoon tooltip pictures (shulker contents, food values): the part Minecraft draws inside a tooltip. */
    public static void registerTooltipPictures() {
        PictureTooltipComponent.register();
    }

    /** Whether the keyboard key bound to {@code key} is physically held (also inside screens, where key bindings pause). */
    /** Adds a widget (drawn and clickable) to a screen that has just been set up. */
    public static void addWidget(net.minecraft.client.gui.screens.Screen screen, net.minecraft.client.gui.components.AbstractWidget w) {
        net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(w);
    }

    /** 3D Skins: the system's file picker for .bbmodel files; {@code done} gets the path, or null if cancelled. */
    public static void pickModelFile(String title, String filterName, java.util.function.Consumer<String> done) {
        Thread t = new Thread(() -> {
            String path = null;
            try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(1);
                filters.put(stack.UTF8("*.bbmodel")).flip();
                path = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(title, "", filters, filterName, false);
            } catch (Throwable e) {
                dev.cobalmoon.core.CobalmoonClient.LOG.warn("File picker failed", e);
            }
            String picked = path;
            Minecraft.getInstance().execute(() -> done.accept(picked));
        }, "Cobalmoon file picker");
        t.setDaemon(true);
        t.start();
    }

    /** 3D Skins: how a model's texture is drawn (cut-out, both sides, entity lighting). */
    public static net.minecraft.client.renderer.rendertype.RenderType modelRenderType(net.minecraft.resources.Identifier texture) {
        return net.minecraft.client.renderer.rendertype.RenderTypes.entityCutoutNoCull(texture);
    }

    /** Inventory Tweaks: puts the (free) cursor at (x, y) in window pixels. */
    public static void moveCursor(double x, double y) {
        com.mojang.blaze3d.platform.InputConstants.grabOrReleaseMouse(net.minecraft.client.Minecraft.getInstance().getWindow(), org.lwjgl.glfw.GLFW.GLFW_CURSOR_NORMAL, x, y);
    }

    /** Whether a keyboard key (by the code key events carry) is held right now. */
    public static boolean isKeyDown(int code) {
        return code >= 0 && com.mojang.blaze3d.platform.InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), code);
    }

    /** Whether F3 (Minecraft's debug key) is held right now. */
    public static boolean isF3Down() {
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), com.mojang.blaze3d.platform.InputConstants.KEY_F3);
    }

    public static boolean isPhysicalKeyDown(net.minecraft.client.KeyMapping key) {
        int code = dev.cobalmoon.core.modules.ShulkerTooltips.keyCode(key);
        if (code < 0 || key.saveString().startsWith("key.mouse")) return false;
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), code);
    }

    /** The game's main camera (renamed between versions). */
    public static net.minecraft.client.Camera mainCamera() {
        return net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera();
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
        net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(g, ax0, ay0, ax1, ay1,
                Math.max(1, Math.round(size * k)), 0.0625f, look[0], look[1], entity);
    }

    /** Health Indicators: the camera is captured by HealthCameraMixin on this version. */
    public static void registerHealthIndicators() {}

    /** The render target the game draws its picture into (Replay Mod copies frames from it). */
    public static com.mojang.blaze3d.pipeline.RenderTarget mainRenderTarget() {
        return net.minecraft.client.Minecraft.getInstance().getMainRenderTarget();
    }

    private static com.mojang.blaze3d.pipeline.RenderPipeline glowPipeline;

    /**
     * Glow Outline (1.21.11): textured silhouettes in the outline colour, moved in screen space by the shader and put
     * behind everything at a fixed depth per ring (a ring must be strictly nearer to win a pixel, so copies of one
     * ring never stack).
     */
    public static com.mojang.blaze3d.pipeline.RenderPipeline glowPipeline() {
        if (glowPipeline == null) {
            glowPipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
                    .withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "pipeline/glow_outline"))
                    .withUniform("Globals", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
                    .withUniform("DynamicTransforms", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
                    .withUniform("Projection", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
                    .withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/glow_outline"))
                    .withFragmentShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/glow_outline"))
                    .withSampler("Sampler0")
                    .withSampler("Sampler1")
                    .withCull(false)
                    .withBlend(com.mojang.blaze3d.pipeline.BlendFunction.TRANSLUCENT)
                    .withDepthTestFunction(com.mojang.blaze3d.platform.DepthTestFunction.LESS_DEPTH_TEST)
                    .withDepthWrite(true)
                    .withVertexFormat(com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS)
                    .build();
        }
        return glowPipeline;
    }

    private static com.mojang.blaze3d.pipeline.RenderPipeline skyPipeline, skyPipelineBlend;

    /**
     * Custom Skies (1.21.11): the procedural sky layers, set up like vanilla's sun (light added onto the sky, no depth
     * writes) but with Cobalmoon's own shader and no texture. Both sides drawn.
     */
    public static com.mojang.blaze3d.pipeline.RenderPipeline skyPipeline() {
        if (skyPipeline == null) skyPipeline = buildSkyPipeline(false);
        return skyPipeline;
    }

    /** The same, blended over the sky instead of added (it can darken: the disc of an eclipse). */
    public static com.mojang.blaze3d.pipeline.RenderPipeline skyPipelineBlend() {
        if (skyPipelineBlend == null) skyPipelineBlend = buildSkyPipeline(true);
        return skyPipelineBlend;
    }

    private static com.mojang.blaze3d.pipeline.RenderPipeline buildSkyPipeline(boolean blend) {
        {
            return com.mojang.blaze3d.pipeline.RenderPipeline.builder()
                    .withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "pipeline/sky_procedural" + (blend ? "_blend" : "")))
                    .withUniform("DynamicTransforms", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
                    .withUniform("Projection", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
                    .withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/sky_procedural"))
                    .withFragmentShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "core/sky_procedural"))
                    .withBlend(blend ? com.mojang.blaze3d.pipeline.BlendFunction.TRANSLUCENT : com.mojang.blaze3d.pipeline.BlendFunction.OVERLAY)
                    .withDepthWrite(false)
                    .withCull(false)
                    .withVertexFormat(com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS)
                    .build();
        }
    }

    /** Floating Lyrics (1.21.11): the lines drawn after the entities, depth-tested (walls hide them). */
    public static void registerLyrics() {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            if (!dev.cobalmoon.core.modules.ExtraHudModules.Music.lyricsActive() || ctx.consumers() == null) return;
            var cam = ctx.worldState().cameraRenderState.pos;
            var buffers = ctx.consumers();
            var font = Minecraft.getInstance().font;
            dev.cobalmoon.core.modules.ExtraHudModules.Music.renderLyrics((pose, text, x, y, argb, shadow, bg, outline) -> {
                var seq = net.minecraft.network.chat.Component.literal(text).getVisualOrderText();
                if (bg != 0) font.drawInBatch(seq, x, y, argb, false, pose.last().pose(), buffers,
                        net.minecraft.client.gui.Font.DisplayMode.NORMAL, bg, 0xF000F0);
                if (outline != 0) font.drawInBatch8xOutline(seq, x, y, argb, outline, pose.last().pose(), buffers, 0xF000F0);
                else if (bg == 0) font.drawInBatch(seq, x, y, argb, shadow, pose.last().pose(), buffers,
                        net.minecraft.client.gui.Font.DisplayMode.NORMAL, 0, 0xF000F0);
            }, ctx.matrices(), cam);
        });
    }

    /** The system's file picker for one kind of file ({@code ext} without the dot); {@code done} gets the path or null. */
    public static void pickFile(String title, String filterName, String ext, java.util.function.Consumer<String> done) {
        Thread t = new Thread(() -> {
            String path = null;
            try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(1);
                filters.put(stack.UTF8("*." + ext)).flip();
                path = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(title, "", filters, filterName, false);
            } catch (Throwable e) {
                dev.cobalmoon.core.CobalmoonClient.LOG.warn("File picker failed", e);
            }
            String picked = path;
            Minecraft.getInstance().execute(() -> done.accept(picked));
        }, "Cobalmoon file picker");
        t.setDaemon(true);
        t.start();
    }
}

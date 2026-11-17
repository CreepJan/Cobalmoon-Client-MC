/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.glint;

import com.mojang.blaze3d.platform.NativeImage;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.modules.CustomGlint;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import org.joml.Matrix4f;

import java.io.InputStream;
import java.lang.reflect.Method;

/**
 * The GPU side of Custom Glint, shared by both game versions: one painted texture and one glint render type
 * per hand. The render type is vanilla's own glint pipeline (so shaders and mods treat it like any glint) with
 * Cobalmoon's texture and its own animation (speed, direction, scale). Textures are repainted on the client
 * tick after a setting changes, never in the middle of drawing a frame.
 */
public final class GlintRender {
    private static final Identifier MAIN_TEX = Identifier.fromNamespaceAndPath("cobalmoon", "glint/main");
    private static final Identifier OFF_TEX = Identifier.fromNamespaceAndPath("cobalmoon", "glint/off");
    private static final Identifier VANILLA = Identifier.withDefaultNamespace("textures/misc/enchanted_glint_item.png");

    private static RenderType mainType, offType;
    private static volatile boolean mainDirty = true, offDirty = true;
    private static boolean mainReady, offReady;
    private static int[] vanillaPixels;
    private static int vanillaW, vanillaH;

    private GlintRender() {}

    /** The texture's path for the menu canvas ({@code assets/cobalmoon/<path>}). */
    public static String texturePath(InteractionHand h) { return h == InteractionHand.MAIN_HAND ? "glint/main" : "glint/off"; }

    public static void markDirty(InteractionHand h) {
        if (h == InteractionHand.MAIN_HAND) mainDirty = true;
        else offDirty = true;
    }

    public static boolean ready(InteractionHand h) { return h == InteractionHand.MAIN_HAND ? mainReady : offReady; }

    /** Called every client tick: repaints what changed (only while the module is on). */
    public static void tick() {
        CustomGlint m = CustomGlint.module();
        if (m == null || !m.isEnabled()) return;
        if (mainDirty) {
            mainDirty = false;
            paint(m.main);
            mainReady = true;
        }
        if (offDirty) {
            offDirty = false;
            paint(m.off);
            offReady = true;
        }
    }

    private static void paint(CustomGlint.Hand hand) {
        try {
            GlintPainter.Spec spec = hand.spec();
            if (spec.style() == GlintPainter.Style.VANILLA) loadVanilla();
            boolean vanilla = spec.style() == GlintPainter.Style.VANILLA && vanillaPixels != null;
            int w = vanilla ? vanillaW : GlintPainter.SIZE, h = vanilla ? vanillaH : GlintPainter.SIZE;
            int[] px = GlintPainter.paint(spec, GlintPainter.SIZE, vanillaPixels, vanillaW, vanillaH);
            NativeImage img = new NativeImage(w, h, false);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setPixel(x, y, px[y * w + x]);
            Identifier id = hand.hand == InteractionHand.MAIN_HAND ? MAIN_TEX : OFF_TEX;
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Cobalmoon glint " + id.getPath(), img));
        } catch (RuntimeException e) {
            CobalmoonClient.LOG.warn("Custom Glint: could not paint the {} texture", hand.hand, e);
        }
    }

    private static void loadVanilla() {
        if (vanillaPixels != null) return;
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(VANILLA);
            if (res.isEmpty()) return;
            try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
                vanillaW = img.getWidth();
                vanillaH = img.getHeight();
                int[] px = new int[vanillaW * vanillaH];
                for (int y = 0; y < vanillaH; y++) for (int x = 0; x < vanillaW; x++) px[y * vanillaW + x] = img.getPixel(x, y);
                vanillaPixels = px;
            }
        } catch (Exception e) {
            CobalmoonClient.LOG.warn("Custom Glint: could not read vanilla's glint texture", e);
        }
    }

    /** The glint render type for a hand (made on first use). */
    public static RenderType type(InteractionHand h) {
        if (h == InteractionHand.MAIN_HAND) {
            if (mainType == null) mainType = create("cobalmoon_glint_main", MAIN_TEX, InteractionHand.MAIN_HAND);
            return mainType;
        }
        if (offType == null) offType = create("cobalmoon_glint_off", OFF_TEX, InteractionHand.OFF_HAND);
        return offType;
    }

    private static RenderType create(String name, Identifier tex, InteractionHand hand) {
        TextureTransform anim = new TextureTransform(name + "_texturing", () -> matrix(hand, System.currentTimeMillis()));
        return RenderType.create(name, RenderSetup.builder(RenderPipelines.GLINT)
                .withTexture("Sampler0", tex)
                .setTextureTransform(anim)
                .createRenderSetup());
    }

    /**
     * The texture matrix: scrolls the pattern along the chosen direction at the chosen speed (scaled by
     * vanilla's own "glint speed" option, so turning that to 0 still stops it) and sizes it.
     */
    public static Matrix4f matrix(InteractionHand hand, long millis) {
        CustomGlint m = CustomGlint.module();
        double speed = 1, dirDeg = 10, scale = 1;
        if (m != null) {
            CustomGlint.Hand h = m.hand(hand);
            speed = h.speed.get();
            dirDeg = h.direction.get();
            scale = h.scale.get();
        }
        double vanillaSpeed = 0.5;
        try {
            vanillaSpeed = Minecraft.getInstance().options.glintSpeed().get();
        } catch (RuntimeException ignored) {
            // options not ready yet
        }
        return matrix(speed * vanillaSpeed / 0.5, dirDeg, scale, millis);
    }

    /** Pure part of {@link #matrix(InteractionHand, long)}; tested. */
    public static Matrix4f matrix(double speed, double directionDeg, double scale, long millis) {
        double cycle = 6000.0; // one full pass every 6 s at speed 1
        float offset = (float) (((millis * speed) % cycle) / cycle);
        float a = (float) Math.toRadians(directionDeg);
        Matrix4f mat = new Matrix4f().translation((float) Math.cos(a) * -offset, (float) Math.sin(a) * offset, 0f);
        mat.rotateZ(a);
        mat.scale((float) (8.0 / Math.max(0.05, scale))); // vanilla's item glint uses 8; bigger "scale" = bigger pattern
        return mat;
    }

    // ---- shader packs ----------------------------------------------------------------------------------

    private static Method irisInstance, irisInUse;
    private static boolean irisLooked;

    /** True while an Iris shader pack is on (looked up by reflection: no dependency on Iris). */
    public static boolean shaderPackInUse() {
        if (!irisLooked) {
            irisLooked = true;
            if (FabricLoader.getInstance().isModLoaded("iris")) {
                try {
                    Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    irisInstance = api.getMethod("getInstance");
                    irisInUse = api.getMethod("isShaderPackInUse");
                } catch (ReflectiveOperationException | LinkageError e) {
                    irisInstance = null;
                }
            }
        }
        if (irisInstance == null) return false;
        try {
            return (Boolean) irisInUse.invoke(irisInstance.invoke(null));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.glint;

import com.mojang.blaze3d.platform.NativeImage;
import dev.cobalmoon.core.compat.Platform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * The GPU side of Glow Outline, shared by both game versions: one render type per texture the outlined models use
 * (the player's skin, the item atlas) with Cobalmoon's outline pipeline ({@link Platform#glowPipeline()}, built for
 * each version's renderer), and a 1×1 parameter texture with the colour and opacity (the pulse lives there too, so
 * it is the only thing updated while it breathes: one pixel per frame).
 */
public final class GlowRender {
    private static final Identifier PARAMS = Identifier.fromNamespaceAndPath("cobalmoon", "textures/effect/glow_params.png");
    private static final Map<Identifier, RenderType> TYPES = new HashMap<>();
    private static DynamicTexture params;
    private static int uploaded;

    private GlowRender() {}

    /** The outline render type for models drawn with {@code texture}. */
    public static RenderType type(Identifier texture) {
        refreshParams();
        return TYPES.computeIfAbsent(texture, t -> RenderType.create("cobalmoon_glow_outline_" + t.getPath().replaceAll("[^a-z0-9_]", "_"),
                RenderSetup.builder(Platform.glowPipeline())
                        .withTexture("Sampler0", t)
                        .withTexture("Sampler1", PARAMS)
                        .createRenderSetup()));
    }

    /** Uploads the colour and opacity when they changed (every frame only while pulsing). Render thread. */
    private static void refreshParams() {
        int argb = GlowOutline.params();
        if (params == null) {
            NativeImage img = new NativeImage(1, 1, false);
            img.setPixel(0, 0, argb);
            params = new DynamicTexture(() -> "Cobalmoon glow outline", img);
            Minecraft.getInstance().getTextureManager().register(PARAMS, params);
            uploaded = argb;
            return;
        }
        if (argb == uploaded) return;
        params.getPixels().setPixel(0, 0, argb);
        params.upload();
        uploaded = argb;
    }
}

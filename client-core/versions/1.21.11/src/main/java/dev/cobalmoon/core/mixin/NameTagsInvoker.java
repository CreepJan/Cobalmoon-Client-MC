/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Name Tags (1.21.11): lets 3D Skins, which replaces your whole player, still submit your name tag. */
@Mixin(EntityRenderer.class)
public interface NameTagsInvoker {
    @Invoker("submitNameTag")
    void cobalmoon$submitName(EntityRenderState state, PoseStack pose, SubmitNodeCollector collector, net.minecraft.client.renderer.state.CameraRenderState camera);
}

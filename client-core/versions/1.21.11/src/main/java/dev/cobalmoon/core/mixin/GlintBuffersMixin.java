/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import dev.cobalmoon.core.glint.GlintRender;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.SequencedMap;

/**
 * Custom Glint (1.21.11): gives Cobalmoon's two glint render types their own buffers, as vanilla does for its
 * glints. A glint is drawn together with the item, so it cannot share the one buffer that is flushed whenever
 * another render type is asked for.
 */
@Mixin(value = RenderBuffers.class, priority = 1100)
abstract class GlintBuffersMixin {
    @ModifyArg(method = "<init>", index = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/MultiBufferSource;immediateWithBuffers(Ljava/util/SequencedMap;Lcom/mojang/blaze3d/vertex/ByteBufferBuilder;)Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;"))
    private SequencedMap<RenderType, ByteBufferBuilder> cobalmoon$glintBuffers(SequencedMap<RenderType, ByteBufferBuilder> fixed) {
        for (InteractionHand h : InteractionHand.values()) {
            RenderType t = GlintRender.type(h);
            fixed.put(t, new ByteBufferBuilder(t.bufferSize())); // a linked map: added after vanilla's glints
        }
        return fixed;
    }
}

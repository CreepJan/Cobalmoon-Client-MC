/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.MobSize;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mob Size (same on 1.21.11 and 26.x): the drawn size of a living entity, set on its render state right after
 * Minecraft filled it. The name tag moves with the model's height so it stays above it. The entity is never touched.
 */
@Mixin(value = LivingEntityRenderer.class, priority = 1100)
abstract class MobSizeMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void cobalmoon$size(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo ci) {
        float f = MobSize.factor(entity);
        if (f == 1f) return;
        state.scale *= f;
        if (state.nameTagAttachment != null) state.nameTagAttachment = state.nameTagAttachment.scale(f);
    }
}

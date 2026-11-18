/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cobalmoon.core.modules.HitColorModule;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hit Colour (same on 1.21.11 and 26.x): each living entity picks the hurt row for how far its flash has faded,
 * instead of vanilla's "hurt or not". Only which row of the overlay texture is sampled changes; the entity's
 * hurt time, health and everything else are read, never written.
 */
@Mixin(value = LivingEntityRenderer.class, priority = 1100)
abstract class HitColorRowMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void cobalmoon$hitRow(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo ci) {
        ((HitColorModule.State) state).cobalmoon$setHitRow(HitColorModule.overlayRow(entity));
    }

    @WrapOperation(method = "getOverlayCoords", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/OverlayTexture;v(Z)I"))
    private static int cobalmoon$row(boolean hurt, Operation<Integer> original, @Local(argsOnly = true) LivingEntityRenderState state) {
        int row = ((HitColorModule.State) state).cobalmoon$hitRow();
        if (row == HitColorModule.VANILLA_ROW) return original.call(hurt);
        if (row == HitColorModule.NO_FLASH) return original.call(false);
        return row;
    }
}

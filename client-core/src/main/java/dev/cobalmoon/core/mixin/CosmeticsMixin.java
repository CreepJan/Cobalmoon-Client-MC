/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.Cosmetics;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cosmetics (same on 1.21.11 and 26.x): capes shown or hidden and their swing, on the player's render state. */
@Mixin(value = AvatarRenderer.class, priority = 1100)
abstract class CosmeticsMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"))
    private void cobalmoon$capes(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        state.showCape = Cosmetics.showCape(avatar, state.showCape);
        float k = Cosmetics.capeMotion();
        if (k != 1f) {
            state.capeFlap *= k;
            state.capeLean *= k;
            state.capeLean2 *= k;
        }
    }
}

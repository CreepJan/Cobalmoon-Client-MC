/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.Skins3D;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 3D Skins (same on 1.21.11 and 26.x): decided while the player's render state is prepared (so a menu preview, drawn
 * later, still knows it): only your own player, in third person or the preview.
 */
@Mixin(value = AvatarRenderer.class, priority = 1100)
abstract class Skins3dExtractMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"))
    private void cobalmoon$skin3d(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        ((Skins3D.State) state).cobalmoon$setSkin3d(Skins3D.replaces(avatar));
    }
}

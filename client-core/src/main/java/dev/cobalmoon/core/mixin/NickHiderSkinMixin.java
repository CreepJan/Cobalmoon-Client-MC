/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.NickHider;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Nick Hider (same on 1.21.11 and 26.x): a player drawn with Minecraft's default skin for their id. */
@Mixin(value = AvatarRenderer.class, priority = 1100)
abstract class NickHiderSkinMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"))
    private void cobalmoon$skin(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        if (NickHider.defaultSkin(avatar)) state.skin = DefaultPlayerSkin.get(avatar.getUUID());
    }
}

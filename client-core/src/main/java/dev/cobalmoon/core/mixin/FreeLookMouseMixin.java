/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.FreeLook;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * FreeLook (same on 1.21.11 and 26.x): while it is active, mouse movement turns the camera instead of the
 * player, so the player's rotation (what movement, attacks and the server use) stays as it was.
 */
@Mixin(value = MouseHandler.class, priority = 1100)
abstract class FreeLookMouseMixin {
    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void cobalmoon$freeLook(LocalPlayer player, double dx, double dy, Operation<Void> original) {
        if (FreeLook.capturing()) FreeLook.turn(dx, dy);
        else original.call(player, dx, dy);
    }
}

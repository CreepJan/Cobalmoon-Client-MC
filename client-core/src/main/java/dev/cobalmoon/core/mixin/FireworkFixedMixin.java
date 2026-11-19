/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.FireworkFixed;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Firework Fixed: while gliding with a rocket, the right click skips the block under the crosshair (nothing is sent
 * for it) and the game goes on to its normal "use item" step, the same as aiming at the sky. Same code in 1.21.11
 * and 26.3.
 */
@Mixin(value = Minecraft.class, priority = 1100)
abstract class FireworkFixedMixin {
    @WrapOperation(method = "startUseItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;useItemOn(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult cobalmoon$rocketFirst(MultiPlayerGameMode gameMode, LocalPlayer player, InteractionHand hand,
                                                    BlockHitResult hit, Operation<InteractionResult> original) {
        if (FireworkFixed.skipBlock(player, hand)) return InteractionResult.PASS;
        return original.call(gameMode, player, hand, hit);
    }
}

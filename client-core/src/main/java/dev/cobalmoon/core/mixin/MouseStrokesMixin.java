/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.MouseStrokes;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mouse Strokes: reads the relative turn the mouse handler passes on (same call in 1.21.11 and 26.3) and lets it
 * through unchanged, so aiming and sensitivity are exactly as before.
 */
@Mixin(value = MouseHandler.class, priority = 1000)
abstract class MouseStrokesMixin {
    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void cobalmoon$strokes(LocalPlayer player, double dx, double dy, Operation<Void> original) {
        MouseStrokes.turned(dx, dy);
        original.call(player, dx, dy);
    }
}

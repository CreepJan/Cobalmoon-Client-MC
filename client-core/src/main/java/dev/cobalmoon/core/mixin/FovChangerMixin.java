/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.FovChanger;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** FOV Changer (same on 1.21.11 and 26.x): the FOV multiplier from your state, per state. Drawing only. */
@Mixin(value = AbstractClientPlayer.class, priority = 1100)
abstract class FovChangerMixin {
    @ModifyReturnValue(method = "getFieldOfViewModifier", at = @At("RETURN"))
    private float cobalmoon$fov(float vanilla) {
        return FovChanger.modifier((AbstractClientPlayer) (Object) this, vanilla);
    }
}

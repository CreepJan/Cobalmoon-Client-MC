/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cobalmoon.core.modules.MenuBlur;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Menu Blur (26.3): the radius of Minecraft's menu blur, read where the game passes it to the blur effect. */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class MenuBlurRadiusMixin {
    @ModifyExpressionValue(method = "extractOptions", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Options;getMenuBackgroundBlurriness()I"))
    private int cobalmoon$radius(int vanilla) {
        return MenuBlur.radius(vanilla);
    }
}

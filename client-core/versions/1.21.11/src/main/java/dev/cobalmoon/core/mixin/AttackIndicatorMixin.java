/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cobalmoon.core.modules.AttackIndicator;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * While Cobalmoon's attack indicator is on, vanilla's one (crosshair or hotbar) reads as "off" so there are never
 * two. Only what is drawn changes: the option itself, and the cooldown, stay untouched (1.21.11).
 */
@Mixin(value = Gui.class, priority = 1100)
abstract class AttackIndicatorMixin {
    @ModifyExpressionValue(method = {"renderCrosshair", "renderItemHotbar"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object cobalmoon$hideVanilla(Object original) {
        return original instanceof AttackIndicatorStatus && AttackIndicator.hidesVanilla() ? AttackIndicatorStatus.OFF : original;
    }
}

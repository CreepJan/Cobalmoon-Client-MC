/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.MobSize;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Mob Size (same on 1.21.11 and 26.x): models drawn in menus (inventory, Player Model) keep their normal size. */
@Mixin(value = InventoryScreen.class, priority = 1100)
abstract class MobSizeGuiMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
            at = @At("HEAD"))
    private static void cobalmoon$enter(LivingEntity entity, CallbackInfoReturnable<?> cir) {
        MobSize.enterGui();
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
            at = @At("RETURN"))
    private static void cobalmoon$leave(LivingEntity entity, CallbackInfoReturnable<?> cir) {
        MobSize.leaveGui();
    }
}

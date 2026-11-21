/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.TwoDItems;
import net.minecraft.client.renderer.entity.state.ItemClusterRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 2D Items (same on 1.21.11 and 26.x): a dropped item that becomes a sprite takes its inventory model instead of its
 * ground model, sized so it is as big as the ground model was. Only the model picked for drawing changes.
 */
@Mixin(value = ItemClusterRenderState.class, priority = 1100)
abstract class TwoDItemsClusterMixin {
    @WrapOperation(method = "extractItemGroupRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForNonLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/Entity;)V"))
    private void cobalmoon$sprite(ItemModelResolver resolver, ItemStackRenderState out, ItemStack stack, ItemDisplayContext context,
                                  Entity entity, Operation<Void> original) {
        original.call(resolver, out, stack, context, entity);
        if (!((Object) this instanceof TwoDItems.State s)) return;
        AABB ground = out.getModelBoundingBox();
        if (!TwoDItems.applies(entity, stack, ground)) {
            s.cobalmoon$setSprite(false, 1f);
            return;
        }
        original.call(resolver, out, stack, ItemDisplayContext.GUI, entity);
        s.cobalmoon$setSprite(true, TwoDItems.scale(ground, out.getModelBoundingBox()));
    }
}

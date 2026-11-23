/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.NameTags;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Name Tags (same on 1.21.11 and 26.x): Minecraft never shows the camera's own name tag; with the module on, your own
 * tag is shown in third person. Every other entity's answer is Minecraft's.
 */
@Mixin(value = LivingEntityRenderer.class, priority = 1100)
abstract class NameTagsShowMixin {
    @ModifyReturnValue(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z", at = @At("RETURN"))
    private boolean cobalmoon$showOwn(boolean shown, LivingEntity entity) {
        return shown || NameTags.showOwn(entity);
    }
}

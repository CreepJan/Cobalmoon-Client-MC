/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.TotemFeatures;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Totem Features (same on 1.21.11 and 26.x): a player's totem count is added to the name tag Minecraft already shows.
 * Whether the tag is shown at all (distance, sneaking, teams, invisibility) stays Minecraft's decision.
 */
@Mixin(value = EntityRenderer.class, priority = 1100)
abstract class TotemNameTagMixin {
    @ModifyReturnValue(method = "getNameTag", at = @At("RETURN"))
    private Component cobalmoon$totemCount(Component tag, Entity entity) {
        return TotemFeatures.nameTag(entity, tag);
    }
}

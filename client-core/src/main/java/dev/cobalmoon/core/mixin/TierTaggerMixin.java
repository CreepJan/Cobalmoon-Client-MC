/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.TierTagger;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tier Tagger (same on 1.21.11 and 26.x): a known MCTiers tier before a player's name tag. */
@Mixin(value = EntityRenderer.class, priority = 1000)
abstract class TierTaggerMixin {
    @ModifyReturnValue(method = "getNameTag", at = @At("RETURN"))
    private Component cobalmoon$tier(Component tag, Entity entity) {
        return TierTagger.nameTag(entity, tag);
    }
}

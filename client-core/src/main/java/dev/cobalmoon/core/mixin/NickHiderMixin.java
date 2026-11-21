/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.NickHider;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Nick Hider (same on 1.21.11 and 26.x): name tags with your alias, or other players' hidden. */
@Mixin(value = EntityRenderer.class, priority = 1050)
abstract class NickHiderMixin {
    @ModifyReturnValue(method = "getNameTag", at = @At("RETURN"))
    private Component cobalmoon$nick(Component tag, Entity entity) {
        return NickHider.nameTag(entity, tag);
    }
}

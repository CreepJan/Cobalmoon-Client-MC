/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.NameTags;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Name Tags (1.21.11): a tag that is not drawn through walls is drawn half transparent by Minecraft (its "sneaking"
 * look). Your own tag is kept off the see-through pass but drawn opaque. Other tags are unchanged.
 */
@Mixin(value = NameTagFeatureRenderer.Storage.class, priority = 1100)
abstract class NameTagsDrawMixin {
    @ModifyConstant(method = "add", constant = @Constant(intValue = 0x80FFFFFF, ordinal = 1))
    private int cobalmoon$opaque(int color) {
        return NameTags.drawingOwn() ? 0xFFFFFFFF : color;
    }
}

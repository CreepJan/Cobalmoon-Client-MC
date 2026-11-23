/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.NameTags;
import net.minecraft.client.renderer.SubmitNodeCollection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Name Tags (26.3): a tag that is not drawn through walls is drawn half transparent by Minecraft (its "sneaking" look).
 * Your own tag is kept off the see-through pass but drawn opaque. Other tags are unchanged.
 */
@Mixin(value = SubmitNodeCollection.class, priority = 1100)
abstract class NameTagsDrawMixin {
    @ModifyArg(method = "submitNameTag", index = 5,
            at = @At(value = "INVOKE", ordinal = 2, target = "Lnet/minecraft/client/renderer/SubmitNodeCollection;nameTag(Lorg/joml/Matrix4f;FFLnet/minecraft/util/FormattedCharSequence;IIILnet/minecraft/client/gui/Font$DisplayMode;)Lnet/minecraft/client/renderer/feature/TextFeatureRenderer$Submit;"))
    private int cobalmoon$opaque(int color) {
        return NameTags.drawingOwn() ? 0xFFFFFFFF : color;
    }
}

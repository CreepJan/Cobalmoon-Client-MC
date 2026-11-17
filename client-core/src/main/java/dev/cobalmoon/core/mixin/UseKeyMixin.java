/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.SwingAnimations;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Swing animations: marks the moments Minecraft handles a right click, so a swing in between (placing a
 * block, using an item on something) counts as the "use" action. Only observes; changes nothing.
 */
@Mixin(value = Minecraft.class, priority = 1100)
abstract class UseKeyMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"))
    private void cobalmoon$useBegin(CallbackInfo ci) {
        SwingAnimations.useKeyBegin();
    }

    @Inject(method = "startUseItem", at = @At("RETURN"))
    private void cobalmoon$useEnd(CallbackInfo ci) {
        SwingAnimations.useKeyEnd();
    }
}

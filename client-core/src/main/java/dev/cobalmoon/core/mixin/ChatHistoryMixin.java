/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.ChatPlus;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chat Plus (same on 1.21.11 and 26.x): how many lines the chat keeps, and keeping them across worlds. */
@Mixin(value = ChatComponent.class, priority = 1100)
abstract class ChatHistoryMixin {
    @ModifyConstant(method = {"addMessageToDisplayQueue", "addMessageToQueue"}, constant = @Constant(intValue = 100))
    private int cobalmoon$lines(int vanilla) {
        return ChatPlus.maxLines(vanilla);
    }

    @Inject(method = "clearMessages", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$keep(boolean clearSentHistory, CallbackInfo ci) {
        if (ChatPlus.keepOnClear()) ci.cancel();
    }
}

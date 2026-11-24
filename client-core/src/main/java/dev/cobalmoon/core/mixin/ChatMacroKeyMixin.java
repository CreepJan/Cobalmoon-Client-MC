/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.modules.ChatMacros;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chat Macros: notes a key that went down while no screen is open. Only the first "press" event counts (repeats
 * while holding are action 2 and are ignored); Ctrl/Alt combinations and F3 debug combinations are left alone.
 * Observes only: the game handles every key exactly as before.
 */
@Mixin(value = KeyboardHandler.class, priority = 1100)
abstract class ChatMacroKeyMixin {
    @Unique
    private static boolean cobalmoon$f3Down;

    @Inject(method = "keyPress", at = @At("HEAD"))
    private void cobalmoon$macroKey(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (event.key() == InputConstants.KEY_F3) {
            cobalmoon$f3Down = action != 0;
            return;
        }
        if (action == 0 || (action == 1 && !cobalmoon$f3Down)) {
            dev.cobalmoon.core.modules.ModuleKeys.keyEvent(InputConstants.getKey(event), action,
                    event.hasControlDown(), event.hasShiftDown(), event.hasAltDown());
        }
        if (action != 1 || cobalmoon$f3Down || event.hasControlDown() || event.hasAltDown()) return;
        if (Platform.isScreenOpen()) return;
        ChatMacros.keyDown(InputConstants.getKey(event));
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cobalmoon.core.modules.NickHider;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Nick Hider (same on 1.21.11 and 26.x): your alias in the tab list. */
@Mixin(value = PlayerTabOverlay.class, priority = 1100)
abstract class NickHiderTabMixin {
    @ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
    private Component cobalmoon$nick(Component shown, PlayerInfo info) {
        return NickHider.tabName(shown, info.getProfile().name());
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.compat.CobalmoonTitleScreen;
import dev.cobalmoon.core.modules.TitleScreenModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Shows the Cobalmoon title screen wherever the game opens the vanilla one (unless turned off). */
@Mixin(value = Minecraft.class, priority = 1100)
abstract class TitleScreenSwapMixin {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen cobalmoon$swapTitleScreen(Screen screen) {
        // Exactly the vanilla class: subclasses belong to other mods and are left alone.
        if (screen != null && screen.getClass() == TitleScreen.class && TitleScreenModule.active()) {
            return new CobalmoonTitleScreen();
        }
        return screen;
    }
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.gui.components.PlayerSkinWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The skin preview's two player models (wide and slim arms), so the title screen can turn only the head. */
@Mixin(PlayerSkinWidget.class)
public interface PlayerSkinModelsAccessor {
    @Accessor("wideModel")
    net.minecraft.client.model.player.PlayerModel cobalmoon$wideModel();

    @Accessor("slimModel")
    net.minecraft.client.model.player.PlayerModel cobalmoon$slimModel();
}

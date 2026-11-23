/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.BrandHud;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Brand badge (1.21.11 "render", 26.x "extractRenderState"): the player list (Tab) starts below the badge instead of
 * under it. Minecraft starts it at y = 10.
 */
@Mixin(value = PlayerTabOverlay.class, priority = 1100)
abstract class BrandTabSpaceMixin {
    @ModifyConstant(method = {"render", "extractRenderState"}, constant = @Constant(intValue = 10, ordinal = 0))
    private int cobalmoon$belowBadge(int y) {
        return Math.max(y, BrandHud.bottom() + 3);
    }
}

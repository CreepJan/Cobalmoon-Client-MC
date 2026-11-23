/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.BrandHud;
import net.minecraft.client.gui.components.BossHealthOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Brand badge (1.21.11 "render", 26.x "extractRenderState"): the boss bars start below the badge instead of under it.
 * Minecraft puts the first bar at y = 12 with its name 9 pixels above.
 */
@Mixin(value = BossHealthOverlay.class, priority = 1100)
abstract class BrandSpaceMixin {
    @ModifyConstant(method = {"render", "extractRenderState"}, constant = @Constant(intValue = 12, ordinal = 0))
    private int cobalmoon$belowBadge(int y) {
        return Math.max(y, BrandHud.bottom() + 11);
    }
}

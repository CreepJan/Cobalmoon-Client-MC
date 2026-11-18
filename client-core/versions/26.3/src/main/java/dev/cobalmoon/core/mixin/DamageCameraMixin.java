/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Damage Numbers (26.x): nothing to do here. The camera comes from Fabric's level render event, which carries
 * the view and projection matrices on this version (1.21.11 needs this mixin; the mixin list is shared).
 */
@Mixin(value = LevelRenderer.class, priority = 1100)
abstract class DamageCameraMixin {
}

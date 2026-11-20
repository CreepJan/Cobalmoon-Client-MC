/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Health Indicators (26.x): nothing here; the camera comes from Fabric's level render event (see Platform). */
@Mixin(LevelRenderer.class)
abstract class HealthCameraMixin {
}

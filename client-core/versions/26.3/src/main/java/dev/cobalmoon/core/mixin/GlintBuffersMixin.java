/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.renderer.RenderBuffers;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Custom Glint (26.x): nothing to do here. Item draws are batched per render type by the feature renderer,
 * so Cobalmoon's glint needs no buffer of its own (1.21.11 does; the mixin list is shared).
 */
@Mixin(value = RenderBuffers.class, priority = 1100)
abstract class GlintBuffersMixin {
}

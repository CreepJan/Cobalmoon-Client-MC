/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.HitColorModule;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Hit Colour: carries the hurt row an entity draws with this frame (same on 1.21.11 and 26.x). */
@Mixin(value = LivingEntityRenderState.class, priority = 1100)
abstract class HitColorStateMixin implements HitColorModule.State {
    @Unique private int cobalmoon$hitRow = HitColorModule.VANILLA_ROW;

    @Override public int cobalmoon$hitRow() { return cobalmoon$hitRow; }

    @Override public void cobalmoon$setHitRow(int row) { cobalmoon$hitRow = row; }
}

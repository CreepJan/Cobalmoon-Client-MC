/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.TwoDItems;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** 2D Items: whether this frame's dropped item is drawn as a sprite, and its size (same on 1.21.11 and 26.x). */
@Mixin(value = ItemEntityRenderState.class, priority = 1100)
abstract class TwoDItemsStateMixin implements TwoDItems.State {
    @Unique private boolean cobalmoon$sprite;
    @Unique private float cobalmoon$spriteScale = 1f;

    @Override public boolean cobalmoon$sprite() { return cobalmoon$sprite; }

    @Override public float cobalmoon$spriteScale() { return cobalmoon$spriteScale; }

    @Override
    public void cobalmoon$setSprite(boolean on, float scale) {
        cobalmoon$sprite = on;
        cobalmoon$spriteScale = scale;
    }
}

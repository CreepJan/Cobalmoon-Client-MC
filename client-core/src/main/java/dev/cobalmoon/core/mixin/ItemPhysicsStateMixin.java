/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.ItemPhysics;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Item Physics: carries this frame's pose of a dropped item (same on 1.21.11 and 26.x). */
@Mixin(value = ItemEntityRenderState.class, priority = 1100)
abstract class ItemPhysicsStateMixin implements ItemPhysics.State {
    @Unique private boolean cobalmoon$physics;
    @Unique private float cobalmoon$angle, cobalmoon$yaw;

    @Override public boolean cobalmoon$physics() { return cobalmoon$physics; }

    @Override public float cobalmoon$angle() { return cobalmoon$angle; }

    @Override public float cobalmoon$yaw() { return cobalmoon$yaw; }

    @Override
    public void cobalmoon$setPhysics(boolean on, float angleRad, float yawRad) {
        cobalmoon$physics = on;
        cobalmoon$angle = angleRad;
        cobalmoon$yaw = yawRad;
    }
}

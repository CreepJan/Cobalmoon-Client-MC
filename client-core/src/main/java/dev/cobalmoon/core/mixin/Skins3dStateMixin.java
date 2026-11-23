/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.Skins3D;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** 3D Skins: whether this frame draws the 3D model instead of the player (same on 1.21.11 and 26.x). */
@Mixin(value = AvatarRenderState.class, priority = 1100)
abstract class Skins3dStateMixin implements Skins3D.State {
    @Unique private boolean cobalmoon$skin3d;

    @Override public boolean cobalmoon$skin3d() { return cobalmoon$skin3d; }

    @Override public void cobalmoon$setSkin3d(boolean on) { cobalmoon$skin3d = on; }
}

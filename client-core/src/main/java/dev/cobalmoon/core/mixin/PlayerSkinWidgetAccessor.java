/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.gui.components.PlayerSkinWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the title screen turn the skin preview towards the cursor (normally it only turns when dragged). */
@Mixin(PlayerSkinWidget.class)
public interface PlayerSkinWidgetAccessor {
    /** Pitch, in degrees. */
    @Accessor("rotationX")
    void cobalmoon$setRotationX(float value);

    /** Yaw, in degrees. */
    @Accessor("rotationY")
    void cobalmoon$setRotationY(float value);
}

/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.server.level.progress.LevelLoadListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reads the stage the integrated server reports, for the loading screen's text (null on a server). */
@Mixin(LevelLoadTracker.class)
public interface LevelLoadTrackerAccessor {
    @Accessor("serverStage")
    LevelLoadListener.Stage cobalmoon$stage();
}

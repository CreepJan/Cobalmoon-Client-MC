/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import dev.cobalmoon.core.modules.VisualRatio;
import net.minecraft.client.renderer.CachedPerspectiveProjectionMatrixBuffer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Visual Ratio (1.21.11): the first-person hand has its own cached projection, keyed by width, height and FOV.
 * Passing the width for the chosen ratio stretches the hand like the world and refreshes the cache when it changes.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class VisualRatioExtraMixin {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/CachedPerspectiveProjectionMatrixBuffer;getBuffer(IIF)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private GpuBufferSlice cobalmoon$handRatio(CachedPerspectiveProjectionMatrixBuffer buffer, int width, int height, float fov,
                                               Operation<GpuBufferSlice> original) {
        return original.call(buffer, VisualRatio.width(width, height), height, fov);
    }
}

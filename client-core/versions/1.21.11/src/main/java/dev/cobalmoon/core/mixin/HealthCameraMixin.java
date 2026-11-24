/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.cobalmoon.core.modules.HealthIndicators;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Health Indicators (1.21.11): this frame's camera, so indicators can be placed over entities on screen. Reads only. */
@Mixin(value = LevelRenderer.class, priority = 1100)
abstract class HealthCameraMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void cobalmoon$healthCamera(GraphicsResourceAllocator alloc, DeltaTracker delta, boolean outline, Camera camera,
                                        Matrix4f viewRotation, Matrix4f projection, Matrix4f cullingProjection, GpuBufferSlice fog,
                                        Vector4f fogColor, boolean sky, CallbackInfo ci) {
        HealthIndicators.captureCamera(camera.position(), viewRotation, projection);
        dev.cobalmoon.core.render.WorldCamera.capture(camera.position(), viewRotation, projection);
    }
}

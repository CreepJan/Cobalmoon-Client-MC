/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.cobalmoon.core.modules.DamageNumbers;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Damage Numbers (1.21.11): reads this frame's camera (position, view rotation and projection, exactly as the
 * world is drawn with them) so the numbers can be placed on screen. Nothing is changed.
 */
@Mixin(value = LevelRenderer.class, priority = 1100)
abstract class DamageCameraMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void cobalmoon$camera(GraphicsResourceAllocator alloc, DeltaTracker delta, boolean outline, Camera camera,
                                  Matrix4f viewRotation, Matrix4f projection, Matrix4f cullingProjection, GpuBufferSlice fog,
                                  Vector4f fogColor, boolean sky, CallbackInfo ci) {
        var m = DamageNumbers.module();
        if (m != null && m.isEnabled()) DamageNumbers.captureCamera(camera.position(), viewRotation, projection);
    }
}

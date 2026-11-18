/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cobalmoon.core.modules.FreeLook;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * FreeLook (26.3): the camera takes its angles from FreeLook while it is free (or gliding back), instead of the
 * player's view angles. Only where the camera looks changes; the player is never rotated.
 */
@Mixin(value = Camera.class, priority = 1100)
abstract class FreeLookCameraMixin {
    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private float cobalmoon$yaw(float yaw) {
        return FreeLook.cameraYaw(yaw);
    }

    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
    private float cobalmoon$pitch(float pitch) {
        return FreeLook.cameraPitch(pitch);
    }
}

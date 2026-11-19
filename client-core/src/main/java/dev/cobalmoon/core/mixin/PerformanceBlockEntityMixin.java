/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cobalmoon.core.modules.Performance;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Performance (same on 1.21.11 and 26.x): a block entity too far away gets no render state, which the game already
 * treats as "nothing to draw" for it. The block itself and its contents are untouched.
 */
@Mixin(value = BlockEntityRenderDispatcher.class, priority = 1100)
abstract class PerformanceBlockEntityMixin {
    @ModifyReturnValue(method = "tryExtractRenderState", at = @At("RETURN"))
    private BlockEntityRenderState cobalmoon$cull(BlockEntityRenderState state, @Local(argsOnly = true) BlockEntity blockEntity) {
        return state != null && !Performance.keepBlockEntity(blockEntity) ? null : state;
    }
}

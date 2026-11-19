/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cobalmoon.core.modules.Performance;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Performance (same on 1.21.11 and 26.x): far entities and armour stands are not drawn. The entity stays. */
@Mixin(value = EntityRenderDispatcher.class, priority = 1100)
abstract class PerformanceEntityMixin {
    @ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
    private boolean cobalmoon$cull(boolean draw, @Local(argsOnly = true) Entity entity) {
        return draw && Performance.keepEntity(entity);
    }
}

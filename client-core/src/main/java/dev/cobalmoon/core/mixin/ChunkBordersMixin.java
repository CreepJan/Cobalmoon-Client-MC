/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cobalmoon.core.modules.ChunkBorders;
import dev.cobalmoon.core.modules.ChunkBorders.Part;
import net.minecraft.client.renderer.debug.ChunkBorderRenderer;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Chunk Borders (same on 1.21.11 and 26.x): each line Minecraft's chunk-border view draws is kept, hidden or given the
 * chosen colour and width. No line is added. The calls are told apart by their order, which is the same in both
 * versions: 1 outer-corner line, 8 grid lines, 1 inner-corner line, the section box, then 4 section rings.
 */
@Mixin(value = ChunkBorderRenderer.class, priority = 1100)
abstract class ChunkBordersMixin {
    private static final String LINE = "Lnet/minecraft/gizmos/Gizmos;line(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;IF)Lnet/minecraft/gizmos/GizmoProperties;";

    private static GizmoProperties cobalmoon$line(Part part, Vec3 from, Vec3 to, int color, float width, Operation<GizmoProperties> original) {
        ChunkBorders.Style s = ChunkBorders.style(part, color, width);
        return s == null ? null : original.call(from, to, s.color(), s.width()); // the result is never used
    }

    @WrapOperation(method = "emitGizmos", at = @At(value = "INVOKE", target = LINE, ordinal = 0))
    private GizmoProperties cobalmoon$outer(Vec3 from, Vec3 to, int color, float width, Operation<GizmoProperties> original) {
        return cobalmoon$line(Part.OUTER, from, to, color, width, original);
    }

    @WrapOperation(method = "emitGizmos", at = {
            @At(value = "INVOKE", target = LINE, ordinal = 1), @At(value = "INVOKE", target = LINE, ordinal = 2),
            @At(value = "INVOKE", target = LINE, ordinal = 3), @At(value = "INVOKE", target = LINE, ordinal = 4),
            @At(value = "INVOKE", target = LINE, ordinal = 5), @At(value = "INVOKE", target = LINE, ordinal = 6),
            @At(value = "INVOKE", target = LINE, ordinal = 7), @At(value = "INVOKE", target = LINE, ordinal = 8)})
    private GizmoProperties cobalmoon$grid(Vec3 from, Vec3 to, int color, float width, Operation<GizmoProperties> original) {
        return cobalmoon$line(Part.GRID, from, to, color, width, original);
    }

    @WrapOperation(method = "emitGizmos", at = @At(value = "INVOKE", target = LINE, ordinal = 9))
    private GizmoProperties cobalmoon$inner(Vec3 from, Vec3 to, int color, float width, Operation<GizmoProperties> original) {
        return cobalmoon$line(Part.INNER, from, to, color, width, original);
    }

    @WrapOperation(method = "emitGizmos", at = {
            @At(value = "INVOKE", target = LINE, ordinal = 10), @At(value = "INVOKE", target = LINE, ordinal = 11),
            @At(value = "INVOKE", target = LINE, ordinal = 12), @At(value = "INVOKE", target = LINE, ordinal = 13)})
    private GizmoProperties cobalmoon$rings(Vec3 from, Vec3 to, int color, float width, Operation<GizmoProperties> original) {
        return cobalmoon$line(Part.SECTION_RINGS, from, to, color, width, original);
    }

    @WrapOperation(method = "emitGizmos", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gizmos/GizmoStyle;stroke(IF)Lnet/minecraft/gizmos/GizmoStyle;"))
    private GizmoStyle cobalmoon$boxStyle(int color, float width, Operation<GizmoStyle> original) {
        ChunkBorders.Style s = ChunkBorders.style(Part.SECTION_BOX, color, width);
        return s == null ? original.call(color, width) : original.call(s.color(), s.width());
    }

    @WrapOperation(method = "emitGizmos", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gizmos/Gizmos;cuboid(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/gizmos/GizmoStyle;)Lnet/minecraft/gizmos/GizmoProperties;"))
    private GizmoProperties cobalmoon$box(AABB box, GizmoStyle style, Operation<GizmoProperties> original) {
        return ChunkBorders.style(Part.SECTION_BOX, 0, 1f) == null ? null : original.call(box, style);
    }

    @WrapOperation(method = "emitGizmos", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gizmos/GizmoProperties;setAlwaysOnTop()Lnet/minecraft/gizmos/GizmoProperties;"))
    private GizmoProperties cobalmoon$onTop(GizmoProperties box, Operation<GizmoProperties> original) {
        if (box == null) return null; // the box is hidden
        return ChunkBorders.sectionOnTop() ? original.call(box) : box;
    }
}

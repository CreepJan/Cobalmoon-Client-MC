/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cobalmoon.core.atmosphere.SkyMesh;
import dev.cobalmoon.core.atmosphere.SkyPainter;
import dev.cobalmoon.core.atmosphere.SkyTextures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * 1.21.11 sky layers: drawn right after vanilla's sun, moon and stars exactly like them (celestial pipeline,
 * static vertex buffers, one transform + colour per draw, a short render pass each).
 */
public final class SkyDraw implements SkyPainter.Canvas {
    public static final SkyDraw INSTANCE = new SkyDraw();
    private static final Map<SkyMesh, GpuBuffer> BUFFERS = new IdentityHashMap<>();

    private SkyDraw() {}

    /** 1.21.11 opens a short pass per draw, so textures may be uploaded between draws. */
    @Override
    public boolean canUpload() { return true; }

    @Override
    public void draw(SkyMesh mesh, String texture, Matrix4f model, float r, float g, float b, float a) {
        if (a <= 0.004f) return;
        GpuBuffer vertices = BUFFERS.computeIfAbsent(mesh, SkyDraw::upload);
        var tex = Minecraft.getInstance().getTextureManager().getTexture(SkyTextures.id(texture));
        Matrix4f mv = new Matrix4f(RenderSystem.getModelViewStack()).mul(model);
        var transform = RenderSystem.getDynamicUniforms().writeTransform(mv, new Vector4f(r, g, b, a), new Vector3f(), new Matrix4f());
        var indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        int count = mesh.quads() * 6;
        RenderTarget target = Minecraft.getInstance().getMainRenderTarget();
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Cobalmoon sky " + mesh.name,
                target.getColorTextureView(), OptionalInt.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
            pass.setPipeline(RenderPipelines.CELESTIAL);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transform);
            pass.bindTexture("Sampler0", tex.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
            pass.setVertexBuffer(0, vertices);
            pass.setIndexBuffer(indices.getBuffer(count), indices.type());
            pass.drawIndexed(0, 0, count, 1);
        }
    }

    private static GpuBuffer upload(SkyMesh m) {
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(m.vertices * DefaultVertexFormat.POSITION_TEX.getVertexSize())) {
            BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            float[] d = m.data;
            for (int i = 0; i < d.length; i += 5) b.addVertex(d[i], d[i + 1], d[i + 2]).setUv(d[i + 3], d[i + 4]);
            try (MeshData mesh = b.buildOrThrow()) {
                return RenderSystem.getDevice().createBuffer(() -> "Cobalmoon sky " + m.name, GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            }
        }
    }
}

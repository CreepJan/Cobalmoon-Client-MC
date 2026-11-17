/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.cobalmoon.core.atmosphere.SkyMesh;
import dev.cobalmoon.core.atmosphere.SkyPainter;
import dev.cobalmoon.core.atmosphere.SkyTextures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 26.x sky layers: drawn inside vanilla's sky render pass exactly like the sun (celestial pipeline, static
 * vertex buffers, one transform + colour per draw).
 */
public final class SkyDraw implements SkyPainter.Canvas {
    private static final Map<SkyMesh, GpuBuffer> BUFFERS = new IdentityHashMap<>();
    private final RenderPass pass;

    public SkyDraw(RenderPass pass) {
        this.pass = pass;
    }

    @Override
    public void draw(SkyMesh mesh, String texture, Matrix4f model, float r, float g, float b, float a) {
        if (a <= 0.004f) return;
        GpuBuffer vertices = BUFFERS.get(mesh);
        if (vertices == null) return; // uploaded by prepare(), never inside the pass
        var tex = Minecraft.getInstance().getTextureManager().getTexture(SkyTextures.id(texture));
        Matrix4f mv = new Matrix4f(RenderSystem.getModelViewStack()).mul(model);
        var transform = RenderSystem.getDynamicUniforms().writeTransform(mv, new Vector4f(r, g, b, a));
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        int count = mesh.quads() * 6;
        pass.pushDebugGroup(() -> "Cobalmoon sky " + mesh.name);
        pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.CELESTIAL));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transform);
        pass.setUniform("Sampler0", tex.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
        pass.setVertexBuffer(0, vertices.slice());
        pass.setIndexBuffer(indices.getBuffer(count), indices.type());
        pass.drawIndexed(count, 1, 0, 0, 0);
        pass.popDebugGroup();
    }

    /**
     * Creates textures and uploads meshes before vanilla opens its sky render pass: 26.x forbids GPU uploads
     * while a pass is open. Cheap after the first frame (everything is cached).
     */
    public static void prepare() {
        SkyTextures.ensure();
        for (SkyMesh m : SkyPainter.meshes()) BUFFERS.computeIfAbsent(m, SkyDraw::upload);
    }

    private static GpuBuffer upload(SkyMesh m) {
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(m.vertices * DefaultVertexFormat.POSITION_TEX.getVertexSize())) {
            BufferBuilder b = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX);
            float[] d = m.data;
            for (int i = 0; i < d.length; i += 5) b.addVertex(d[i], d[i + 1], d[i + 2]).setUv(d[i + 3], d[i + 4]);
            try (MeshData mesh = b.buildOrThrow()) {
                return RenderSystem.getDevice().createBuffer(() -> "Cobalmoon sky " + m.name, GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            }
        }
    }
}

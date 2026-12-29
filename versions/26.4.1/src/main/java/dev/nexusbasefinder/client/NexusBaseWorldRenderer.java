package dev.nexusbasefinder.client;


import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTranslucentRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

public final class NexusBaseWorldRenderer {
    private static final RenderPipeline THROUGH_WALLS = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("nexusbasefinder", "pipeline/base_markers"))
                    .withDepthStencilState(java.util.Optional.empty())
                    .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.TRIANGLES)
                    .build());
    private static final ByteBufferBuilder ALLOCATOR = new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE);
    private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
    private static MappableRingBuffer vertexBuffer;

    private NexusBaseWorldRenderer() {}

    public static void register() {
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(NexusBaseWorldRenderer::render);
    }

    private static void render(LevelTranslucentRenderContext context) {
        if (!NexusBaseFinderClient.isBaseHighlighting()) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;

        ByteBufferBuilder allocator = ALLOCATOR;
        BufferBuilder buffer = new BufferBuilder(allocator, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        Vec3 camera = context.levelState().cameraRenderState.pos;
        PoseStack matrices = context.poseStack();
        matrices.pushPose();
        matrices.translate(-camera.x, -camera.y, -camera.z);
        Matrix4fc pose = matrices.last().pose();

        Vec3 player = client.player.position();
        for (var pos : NexusBaseFinderClient.renderTargets()) {
            double distanceSq = pos.distToCenterSqr(player);
            if (distanceSq > 256.0 * 256.0) continue;
            float r = 0.15f, g = 0.95f, b = 0.35f;
            addBox(pose, buffer, pos.getX(), pos.getY(), pos.getZ(),
                    pos.getX()+1, pos.getY()+1, pos.getZ()+1, r, g, b, 0.13f);
            float t = 0.035f;
            // Twelve bright edge bars make the block outline readable through terrain.
            addBox(pose, buffer, pos.getX(),pos.getY(),pos.getZ(),pos.getX()+1,pos.getY()+t,pos.getZ()+t,r,g,b,0.95f);
            addBox(pose, buffer, pos.getX(),pos.getY()+1-t,pos.getZ(),pos.getX()+1,pos.getY()+1,pos.getZ()+t,r,g,b,0.95f);
            addBox(pose, buffer, pos.getX(),pos.getY(),pos.getZ()+1-t,pos.getX()+1,pos.getY()+t,pos.getZ()+1,r,g,b,0.95f);
            addBox(pose, buffer, pos.getX(),pos.getY()+1-t,pos.getZ()+1-t,pos.getX()+1,pos.getY()+1,pos.getZ()+1,r,g,b,0.95f);
            addBox(pose, buffer, pos.getX(),pos.getY(),pos.getZ(),pos.getX()+t,pos.getY()+1,pos.getZ()+t,r,g,b,0.95f);
            addBox(pose, buffer, pos.getX()+1-t,pos.getY(),pos.getZ(),pos.getX()+1,pos.getY()+1,pos.getZ()+t,r,g,b,0.95f);
            addBox(pose, buffer, pos.getX(),pos.getY(),pos.getZ()+1-t,pos.getX()+t,pos.getY()+1,pos.getZ()+1,r,g,b,0.95f);
            addBox(pose, buffer, pos.getX()+1-t,pos.getY(),pos.getZ()+1-t,pos.getX()+1,pos.getY()+1,pos.getZ()+1,r,g,b,0.95f);
        }

        // A narrow beacon-like column marks the strongest detected cluster.
        var target = NexusBaseFinderClient.radarTarget();
        if (target != null) {
            double top = Math.min(client.level.getMaxY(), target.getY() + 160);
            float cx = target.getX() + 0.5f, cz = target.getZ() + 0.5f;
            float w = 0.10f;
            addBeam(pose, buffer, cx-w, target.getY()+1, cz-w, cx+w, (float)top, cz+w, 0.10f, 0.85f, 1.0f, 0.48f);
            addBox(pose, buffer, target.getX()+0.28, target.getY()+1.01, target.getZ()+0.28,
                    target.getX()+0.72, target.getY()+1.10, target.getZ()+0.72, 0.1f,0.9f,1f,0.95f);
        }
        matrices.popPose();

        MeshData mesh;
        try { mesh = buffer.buildOrThrow(); } catch (IllegalStateException empty) { return; }
        MeshData.DrawState draw = mesh.drawState();
        VertexFormat format = draw.format();
        int size = draw.vertexCount() * format.getVertexSize();
        if (vertexBuffer == null || vertexBuffer.size() < size) {
            if (vertexBuffer != null) vertexBuffer.close();
            vertexBuffer = new MappableRingBuffer(() -> "Nexus Base Finder markers",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE, size);
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        try (GpuBuffer.MappedView mapped = encoder.mapBuffer(
                vertexBuffer.currentBuffer().slice(0, mesh.vertexBuffer().remaining()), false, true)) {
            MemoryUtil.memCopy(mesh.vertexBuffer(), mapped.data());
        }
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(
                RenderSystem.getModelViewMatrix(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);
        RenderPass pass = context.renderPass();
        pass.setPipeline(THROUGH_WALLS);
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setVertexBuffer(0, vertexBuffer.currentBuffer().slice(0, size));
        pass.draw(draw.vertexCount(), 1, 0, 0);
        mesh.close();
        vertexBuffer.rotate();
    }

    private static void face(Matrix4fc m, BufferBuilder b,
                             float ax,float ay,float az,float bx,float by,float bz,
                             float cx,float cy,float cz,float dx,float dy,float dz,
                             float r,float g,float bl,float a) {
        b.addVertex(m,ax,ay,az).setColor(r,g,bl,a);
        b.addVertex(m,bx,by,bz).setColor(r,g,bl,a);
        b.addVertex(m,cx,cy,cz).setColor(r,g,bl,a);
        b.addVertex(m,ax,ay,az).setColor(r,g,bl,a);
        b.addVertex(m,cx,cy,cz).setColor(r,g,bl,a);
        b.addVertex(m,dx,dy,dz).setColor(r,g,bl,a);
    }

    private static void addBeam(Matrix4fc m, BufferBuilder b, float x1,float y1,float z1,float x2,float y2,float z2,
                                float r,float g,float bl,float a) {
        face(m,b,x1,y1,z2,x2,y1,z2,x2,y2,z2,x1,y2,z2,r,g,bl,a);
        face(m,b,x2,y1,z1,x1,y1,z1,x1,y2,z1,x2,y2,z1,r,g,bl,a);
        face(m,b,x1,y1,z1,x1,y1,z2,x1,y2,z2,x1,y2,z1,r,g,bl,a);
        face(m,b,x2,y1,z2,x2,y1,z1,x2,y2,z1,x2,y2,z2,r,g,bl,a);
    }

    private static void addBox(Matrix4fc m, BufferBuilder b, double ax,double ay,double az,double bx,double by,double bz,
                               float r,float g,float bl,float a) {
        float x1=(float)ax,y1=(float)ay,z1=(float)az,x2=(float)bx,y2=(float)by,z2=(float)bz;
        face(m,b,x1,y1,z2,x2,y1,z2,x2,y2,z2,x1,y2,z2,r,g,bl,a);
        face(m,b,x2,y1,z1,x1,y1,z1,x1,y2,z1,x2,y2,z1,r,g,bl,a);
        face(m,b,x1,y1,z1,x1,y1,z2,x1,y2,z2,x1,y2,z1,r,g,bl,a);
        face(m,b,x2,y1,z2,x2,y1,z1,x2,y2,z1,x2,y2,z2,r,g,bl,a);
        face(m,b,x1,y2,z2,x2,y2,z2,x2,y2,z1,x1,y2,z1,r,g,bl,a);
        face(m,b,x1,y1,z1,x2,y1,z1,x2,y1,z2,x1,y1,z2,r,g,bl,a);
    }
}

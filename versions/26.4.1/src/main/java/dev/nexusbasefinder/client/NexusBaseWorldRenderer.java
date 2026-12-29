package dev.nexusbasefinder.client;

import java.util.Optional;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTranslucentRenderContext;

public final class NexusBaseWorldRenderer {
    // Fabric's staged-buffer pattern avoids manual GPU buffer mapping, a likely source
    // of the previous Vulkan instability. No depth attachment means markers show through walls.
    private static final RenderPipeline THROUGH_WALLS = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("nexusbasefinder", "pipeline/base_markers"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withFragmentShader("core/position_color")
            .withCull(false)
            .withVertexShader("core/position_color")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(Optional.empty())
            .build();
    private static final Vector4f COLOR_MODULATOR = new Vector4f(1f,1f,1f,1f);
    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
    private static final StagedVertexBuffer STAGED_BUFFER =
            new StagedVertexBuffer(() -> "Nexus Base Finder markers", RenderType.SMALL_BUFFER_SIZE);
    private static StagedVertexBuffer.Draw pendingDraw;

    private NexusBaseWorldRenderer() {}

    public static void register() {
        LevelRenderEvents.BEFORE_RENDER_PASS.register(NexusBaseWorldRenderer::prepare);
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(NexusBaseWorldRenderer::draw);
        LevelRenderEvents.AFTER_RENDER_PASS.register(context -> STAGED_BUFFER.endFrame());
    }

    private static void prepare(LevelTerrainRenderContext context) {
        pendingDraw = null;
        Minecraft client = Minecraft.getInstance();
        if (!NexusBaseFinderClient.isBaseHighlighting() || client.level == null || client.player == null) return;
        var topology = THROUGH_WALLS.getPrimitiveTopology();
        var draw = STAGED_BUFFER.appendDraw(THROUGH_WALLS.getVertexFormatBinding(0), topology,
                topology == PrimitiveTopology.QUADS ? RenderSystem.getProjectionType().vertexSorting() : null);
        Vec3 camera = context.levelState().cameraRenderState.pos;
        Matrix4f matrix = new Matrix4f().translate((float)-camera.x,(float)-camera.y,(float)-camera.z);
        VertexConsumer buffer = STAGED_BUFFER.getVertexBuilder(draw);
        Vec3 player = client.player.position();
        for (var pos : NexusBaseFinderClient.renderTargets()) {
            if (pos.distToCenterSqr(player) > 256.0 * 256.0) continue;
            float r=.15f,g=.95f,b=.35f,t=.035f;
            addBox(matrix,buffer,pos.getX(),pos.getY(),pos.getZ(),pos.getX()+1,pos.getY()+1,pos.getZ()+1,r,g,b,.13f);
            addBox(matrix,buffer,pos.getX(),pos.getY(),pos.getZ(),pos.getX()+1,pos.getY()+t,pos.getZ()+t,r,g,b,.95f);
            addBox(matrix,buffer,pos.getX(),pos.getY()+1-t,pos.getZ(),pos.getX()+1,pos.getY()+1,pos.getZ()+t,r,g,b,.95f);
            addBox(matrix,buffer,pos.getX(),pos.getY(),pos.getZ()+1-t,pos.getX()+1,pos.getY()+t,pos.getZ()+1,r,g,b,.95f);
            addBox(matrix,buffer,pos.getX(),pos.getY()+1-t,pos.getZ()+1-t,pos.getX()+1,pos.getY()+1,pos.getZ()+1,r,g,b,.95f);
            addBox(matrix,buffer,pos.getX(),pos.getY(),pos.getZ(),pos.getX()+t,pos.getY()+1,pos.getZ()+t,r,g,b,.95f);
            addBox(matrix,buffer,pos.getX()+1-t,pos.getY(),pos.getZ(),pos.getX()+1,pos.getY()+1,pos.getZ()+t,r,g,b,.95f);
            addBox(matrix,buffer,pos.getX(),pos.getY(),pos.getZ()+1-t,pos.getX()+t,pos.getY()+1,pos.getZ()+1,r,g,b,.95f);
            addBox(matrix,buffer,pos.getX()+1-t,pos.getY(),pos.getZ()+1-t,pos.getX()+1,pos.getY()+1,pos.getZ()+1,r,g,b,.95f);
        }
        var target = NexusBaseFinderClient.radarTarget();
        if (target != null) {
            float top=(float)Math.min(client.level.getMaxY(),target.getY()+160);
            float cx=target.getX()+.5f,cz=target.getZ()+.5f,w=.10f;
            addBeam(matrix,buffer,cx-w,target.getY()+1,cz-w,cx+w,top,cz+w,.10f,.85f,1f,.48f);
            addBox(matrix,buffer,target.getX()+.28,target.getY()+1.01,target.getZ()+.28,
                    target.getX()+.72,target.getY()+1.10,target.getZ()+.72,.1f,.9f,1f,.95f);
        }
        STAGED_BUFFER.upload();
        pendingDraw=draw;
    }

    private static void draw(LevelTranslucentRenderContext context) {
        if (context.oitStage()!=null || pendingDraw==null) return;
        var info=STAGED_BUFFER.getExecuteInfo(pendingDraw);
        if (info==null) return;
        RenderPass pass=context.renderPass();
        GpuBufferSlice transforms=RenderSystem.getDynamicUniforms().writeTransform(
                RenderSystem.getModelViewMatrixCopy(),COLOR_MODULATOR,MODEL_OFFSET,TEXTURE_MATRIX);
        pass.pushDebugGroup(()->"Nexus Base Finder through-wall markers");
        pass.setPipeline(RenderSystem.getCompiledPipeline(THROUGH_WALLS,pass.activeSubpass()));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms",transforms);
        pass.setVertexBuffer(0,info.vertexBuffer().slice());
        pass.setIndexBuffer(info.indexBuffer(),info.indexType());
        pass.drawIndexed(info.indexCount(),1,info.firstIndex(),info.baseVertex(),0);
        pass.popDebugGroup();
    }

    private static void addBeam(Matrix4fc m,VertexConsumer b,float x1,float y1,float z1,float x2,float y2,float z2,
                                float r,float g,float bl,float a) {
        face(m,b,x1,y1,z2,x2,y1,z2,x2,y2,z2,x1,y2,z2,r,g,bl,a);
        face(m,b,x2,y1,z1,x1,y1,z1,x1,y2,z1,x2,y2,z1,r,g,bl,a);
        face(m,b,x1,y1,z1,x1,y1,z2,x1,y2,z2,x1,y2,z1,r,g,bl,a);
        face(m,b,x2,y1,z2,x2,y1,z1,x2,y2,z1,x2,y2,z2,r,g,bl,a);
    }
    private static void face(Matrix4fc m,VertexConsumer b,float ax,float ay,float az,float bx,float by,float bz,
                             float cx,float cy,float cz,float dx,float dy,float dz,float r,float g,float bl,float a) {
        b.addVertex(m,ax,ay,az).setColor(r,g,bl,a);
        b.addVertex(m,bx,by,bz).setColor(r,g,bl,a);
        b.addVertex(m,cx,cy,cz).setColor(r,g,bl,a);
        b.addVertex(m,dx,dy,dz).setColor(r,g,bl,a);
    }
    private static void addBox(Matrix4fc m,VertexConsumer b,double ax,double ay,double az,double bx,double by,double bz,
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

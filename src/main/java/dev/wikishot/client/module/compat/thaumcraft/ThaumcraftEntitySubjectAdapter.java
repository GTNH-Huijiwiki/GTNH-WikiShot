package dev.wikishot.client.module.compat.thaumcraft;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import dev.wikishot.client.module.CompositeSubjectAdapter;

/** Minimal portrait preparation for Thaumcraft entities whose visible state is normally produced by client ticks. */
public final class ThaumcraftEntitySubjectAdapter implements CompositeSubjectAdapter {

    private static final String TAINT_SPORE = "thaumcraft.common.entities.monster.EntityTaintSpore";
    private static final String TAINT_SWARM = "thaumcraft.common.entities.monster.EntityTaintSwarm";
    private static final String FX_SWARM = "thaumcraft.client.fx.particles.FXSwarm";
    private static final int PARTICLE_COUNT = 16;
    private static final double PARTICLE_RADIUS = 0.16D;

    public boolean supports(Entity subject) {
        String className = subject.getClass()
            .getName();
        return TAINT_SPORE.equals(className) || TAINT_SWARM.equals(className);
    }

    @Override
    public Prepared prepare(Entity subject, RenderManager renderManager) {
        try {
            if (TAINT_SPORE.equals(
                subject.getClass()
                    .getName())) {
                prepareTaintSpore(subject);
                return Prepared.empty();
            }
            return prepareTaintSwarm(subject, renderManager);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(
                "Thaumcraft portrait preparation failed for " + subject.getClass()
                    .getName(),
                failure);
        }
    }

    private static void prepareTaintSpore(Entity spore) throws ReflectiveOperationException {
        Method getSporeSize = spore.getClass()
            .getMethod("getSporeSize");
        Field displaySize = spore.getClass()
            .getField("displaySize");
        displaySize.setFloat(spore, ((Number) getSporeSize.invoke(spore)).floatValue());
    }

    private static Prepared prepareTaintSwarm(Entity swarm, RenderManager renderManager)
        throws ReflectiveOperationException {
        Class<?> particleClass = Class.forName(
            FX_SWARM,
            true,
            swarm.getClass()
                .getClassLoader());
        Constructor<?> constructor = particleClass.getConstructor(
            World.class,
            double.class,
            double.class,
            double.class,
            Entity.class,
            float.class,
            float.class,
            float.class,
            float.class,
            float.class,
            float.class);
        List<EntityFX> particles = new ArrayList<>(PARTICLE_COUNT);
        List<Entity> bounds = new ArrayList<>(PARTICLE_COUNT);
        for (int index = 0; index < PARTICLE_COUNT; index++) {
            double angle = Math.PI * 2.0D * index / PARTICLE_COUNT;
            double radius = 0.45D + 0.16D * (index % 3);
            double y = swarm.posY + 0.25D + 0.28D * (index % 6);
            EntityFX particle = (EntityFX) constructor.newInstance(
                swarm.worldObj,
                swarm.posX + Math.cos(angle) * radius,
                y,
                swarm.posZ + Math.sin(angle) * radius,
                swarm,
                0.9F,
                0.2F,
                0.9F,
                0.22F,
                15.0F,
                0.08F);
            particle.prevPosX = particle.posX;
            particle.prevPosY = particle.posY;
            particle.prevPosZ = particle.posZ;
            particles.add(particle);
            bounds.add(particle);
        }
        SwarmParticleRenderer renderer = new SwarmParticleRenderer(particles);
        renderer.setRenderManager(renderManager);
        return new Prepared(
            bounds,
            Collections.singletonList(new Part(swarm, renderer)),
            true,
            "Thaumcraft taint swarm particles prepared");
    }

    private static final class SwarmParticleRenderer extends Render {

        private static final ResourceLocation PARTICLE_TEXTURE = new ResourceLocation(
            "thaumcraft",
            "textures/misc/particles.png");
        private final List<EntityFX> particles;

        private SwarmParticleRenderer(List<EntityFX> particles) {
            this.particles = particles;
        }

        @Override
        public void doRender(Entity entity, double x, double y, double z, float yaw, float partialTicks) {
            FloatBuffer modelView = BufferUtils.createFloatBuffer(16);
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelView);
            double rightX = modelView.get(0);
            double rightY = modelView.get(4);
            double rightZ = modelView.get(8);
            double upX = modelView.get(1);
            double upY = modelView.get(5);
            double upZ = modelView.get(9);

            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            try {
                bindTexture(PARTICLE_TEXTURE);
                GL11.glDepthMask(false);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glAlphaFunc(GL11.GL_GREATER, 1.0F / 255.0F);
                Tessellator tessellator = Tessellator.instance;
                tessellator.startDrawingQuads();
                tessellator.setBrightness(240);
                tessellator.setColorRGBA_F(0.9F, 0.2F, 0.9F, 0.75F);
                for (EntityFX particle : particles) {
                    addParticle(
                        tessellator,
                        x + particle.posX - entity.posX,
                        y + particle.posY - entity.posY,
                        z + particle.posZ - entity.posZ,
                        rightX,
                        rightY,
                        rightZ,
                        upX,
                        upY,
                        upZ);
                }
                tessellator.draw();
            } finally {
                GL11.glPopAttrib();
            }
        }

        private static void addParticle(Tessellator tessellator, double x, double y, double z, double rightX,
            double rightY, double rightZ, double upX, double upY, double upZ) {
            double rx = rightX * PARTICLE_RADIUS;
            double ry = rightY * PARTICLE_RADIUS;
            double rz = rightZ * PARTICLE_RADIUS;
            double ux = upX * PARTICLE_RADIUS;
            double uy = upY * PARTICLE_RADIUS;
            double uz = upZ * PARTICLE_RADIUS;
            // Frame 7 is transparent; the native particle advances to visible frame 8 on its first client tick.
            double minU = 8.0D / 16.0D;
            double maxU = minU + 0.0624375D;
            double minV = 0.25D;
            double maxV = minV + 0.0624375D;
            tessellator.addVertexWithUV(x - rx - ux, y - ry - uy, z - rz - uz, maxU, maxV);
            tessellator.addVertexWithUV(x - rx + ux, y - ry + uy, z - rz + uz, maxU, minV);
            tessellator.addVertexWithUV(x + rx + ux, y + ry + uy, z + rz + uz, minU, minV);
            tessellator.addVertexWithUV(x + rx - ux, y + ry - uy, z + rz - uz, minU, maxV);
        }

        @Override
        protected ResourceLocation getEntityTexture(Entity entity) {
            return PARTICLE_TEXTURE;
        }
    }
}

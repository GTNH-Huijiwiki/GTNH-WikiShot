package dev.wikishot.client.module;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.ReflectionHelper;
import dev.wikishot.WikiShot;
import dev.wikishot.client.render.RenderClock;

/**
 * The moving parts of a running Draconic Evolution reactor that are not drawn by a tile renderer: the core turns on its
 * render counter, the stabilizers spin their cores and rings, and every part shoots a beam at the core. The beams are
 * particles in the game, so they are drawn here by the particle's own render method, one per part, with the time the
 * export holds.
 */
final class DraconicReactorEffects {

    private static final String PACKAGE = "com.brandon3055.draconicevolution.common.tileentities.multiblocktiles.reactor.";
    static final String CORE = PACKAGE + "TileReactorCore";
    static final String STABILIZER = PACKAGE + "TileReactorStabilizer";
    static final String INJECTOR = PACKAGE + "TileReactorEnergyInjector";
    private static final String BEAM = "com.brandon3055.draconicevolution.client.render.particle.ParticleReactorBeam";

    private static boolean beamFailed;

    private DraconicReactorEffects() {}

    static boolean isPart(TileEntity tile) {
        String name = tile.getClass()
            .getName();
        return STABILIZER.equals(name) || INJECTOR.equals(name);
    }

    /** Applies what the game's client tick does to the reactor's tiles, at the tick the export holds. */
    static void advance(TileEntity tile) throws ReflectiveOperationException {
        String name = tile.getClass()
            .getName();
        int tick = RenderClock.tick();
        if (CORE.equals(name)) {
            float speed = (float) Math.min((number(tile, "reactionTemperature") - 20.0D) / 2000.0D, 1.0D);
            set(tile, "renderSpeed", speed);
            set(tile, "renderRotation", tick * speed);
            double max = number(tile, "maxFieldCharge");
            set(
                tile,
                "stabilizerRender",
                (float) Math.min(max > 0 ? number(tile, "fieldCharge") / (max * 0.1D) : 0, 1.0D));
        } else if (STABILIZER.equals(name)) {
            Object core = tile.getClass()
                .getMethod("getMaster")
                .invoke(tile);
            float speed = core == null ? 0.0F
                : core.getClass()
                    .getField("renderSpeed")
                    .getFloat(core);
            float coreSpeed = 30.0F * speed;
            float ringSpeed = 5.0F * speed;
            set(tile, "coreSpeed", coreSpeed);
            set(tile, "ringSpeed", ringSpeed);
            set(tile, "coreRotation", tick * coreSpeed);
            set(tile, "ringRotation", tick * ringSpeed);
            set(tile, "modelIllumination", speed);
        }
    }

    /**
     * Draws the beam of a reactor part at its centre, {@code (x, y, z)} in the scene's model space, when the part is
     * connected to a core that is running.
     */
    static void drawBeam(TileEntity tile, double x, double y, double z) {
        if (beamFailed || !isPart(tile)) return;
        try {
            Class<?> type = Class.forName(
                BEAM,
                true,
                tile.getClass()
                    .getClassLoader());
            Constructor<?> create = type.getConstructor(TileEntity.class);
            EntityFX beam = (EntityFX) create.newInstance(tile);
            beam.posX = beam.prevPosX = x;
            beam.posY = beam.prevPosY = y;
            beam.posZ = beam.prevPosZ = z;
            ReflectionHelper.setPrivateValue(EntityFX.class, beam, RenderClock.tick(), "particleAge", "field_70546_d");
            EntityFX.interpPosX = 0.0D;
            EntityFX.interpPosY = 0.0D;
            EntityFX.interpPosZ = 0.0D;
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            try {
                GL11.glEnable(GL11.GL_BLEND);
                OpenGlHelper.glBlendFunc(
                    GL11.GL_SRC_ALPHA,
                    GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE,
                    GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glDepthMask(false);
                Tessellator tessellator = Tessellator.instance;
                tessellator.startDrawingQuads();
                beam.renderParticle(tessellator, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
                tessellator.draw();
            } finally {
                GL11.glPopAttrib();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            beamFailed = true;
            WikiShot.LOG.warn("Reactor beam not drawn: {}", failure.toString());
        }
    }

    private static double number(Object target, String field) throws ReflectiveOperationException {
        return target.getClass()
            .getField(field)
            .getDouble(target);
    }

    private static void set(Object target, String field, float value) throws ReflectiveOperationException {
        target.getClass()
            .getField(field)
            .setFloat(target, value);
    }

    /** Keeps the reflection helper reachable for tests of the method lookup. */
    static Method method(Class<?> type, String name) throws NoSuchMethodException {
        return type.getMethod(name);
    }
}

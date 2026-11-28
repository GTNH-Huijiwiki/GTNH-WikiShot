package dev.wikishot.client.module.compat.twilightforest;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;

import dev.wikishot.WikiShot;
import dev.wikishot.client.module.CompositeSubjectAdapter;
import dev.wikishot.client.module.EntityPortraitSession;

/** Optional, reflection-only preparation for GTNH Twilight Forest 1.7.10 multipart bosses. */
public final class TwilightForestCompositeSubjectAdapter implements CompositeSubjectAdapter {

    private static final String NAGA = "twilightforest.entity.boss.EntityTFNaga";
    private static final String HYDRA = "twilightforest.entity.boss.EntityTFHydra";
    private static final String SNOW_QUEEN = "twilightforest.entity.boss.EntityTFSnowQueen";
    private static final String SNOW_GUARDIAN = "twilightforest.entity.EntityTFSnowGuardian";
    private static final String HYDRA_HEAD = "twilightforest.entity.boss.EntityTFHydraHead";
    private static final int ACTIVE_HYDRA_HEADS = 3;
    private static final double HYDRA_CENTER_HEAD_HEIGHT = 8.0D;
    private static final double HYDRA_CENTER_HEAD_FORWARD = 7.0D;
    private static final double HYDRA_SIDE_HEAD_HEIGHT = 5.25D;
    private static final double HYDRA_SIDE_HEAD_FORWARD = 5.75D;
    private static final double HYDRA_SIDE_HEAD_SPREAD = 5.75D;
    private static final float HYDRA_SIDE_HEAD_FAN = 18.0F;

    public boolean supports(Entity subject) {
        String className = subject.getClass()
            .getName();
        return NAGA.equals(className) || HYDRA.equals(className)
            || SNOW_QUEEN.equals(className)
            || SNOW_GUARDIAN.equals(className);
    }

    @Override
    public Prepared prepare(Entity subject, RenderManager renderManager) {
        try {
            if (NAGA.equals(
                subject.getClass()
                    .getName())) {
                return prepareNaga(subject, renderManager);
            }
            if (HYDRA.equals(
                subject.getClass()
                    .getName())) {
                return prepareHydra(subject, renderManager);
            }
            if (SNOW_QUEEN.equals(
                subject.getClass()
                    .getName())) {
                return prepareSnowQueen(subject, renderManager);
            }
            if (SNOW_GUARDIAN.equals(
                subject.getClass()
                    .getName())) {
                // Its body is invisible; Twilight Forest equips the visible armor only during spawn initialization.
                ((EntityLiving) subject).onSpawnWithEgg(null);
            }
            return CompositeSubjectAdapter.vanilla()
                .prepare(subject, renderManager);
        } catch (ReflectiveOperationException failure) {
            Throwable cause = failure instanceof InvocationTargetException && failure.getCause() != null
                ? failure.getCause()
                : failure;
            throw new IllegalStateException(
                "Twilight Forest multipart preparation failed for " + subject.getClass()
                    .getName() + ": " + cause,
                cause);
        }
    }

    private static Prepared prepareSnowQueen(Entity queen, RenderManager renderManager)
        throws ReflectiveOperationException {
        Entity[] shields = queen.getParts();
        Method shieldPosition = queen.getClass()
            .getMethod("getIceShieldPosition", float.class, float.class);
        for (int index = 0; index < shields.length; index++) {
            Entity shield = shields[index];
            if (shield == null) continue;
            float angle = 60.0F * index + queen.ticksExisted * 5.0F;
            if (index == shields.length - 1) {
                shield.setPosition(queen.posX, queen.posY - 1.0D, queen.posZ);
            } else {
                Vec3 position = (Vec3) shieldPosition.invoke(queen, angle, 1.0F);
                shield.setPosition(position.xCoord, position.yCoord, position.zCoord);
            }
            shield.rotationYaw = angle;
        }
        return CompositeSubjectAdapter.vanilla()
            .prepare(queen, renderManager);
    }

    private static Prepared prepareNaga(Entity naga, RenderManager renderManager) {
        Entity[] parts = naga.getParts();
        if (parts == null || parts.length == 0) {
            return new Prepared(new ArrayList<Entity>(), new ArrayList<Part>(), false, "Naga returned no segments");
        }
        List<Entity> declared = new ArrayList<>();
        List<Part> renderable = new ArrayList<>();
        double x = naga.posX;
        double y = naga.posY + 0.35D;
        double z = naga.posZ;
        for (int index = 0; index < parts.length; index++) {
            Entity segment = parts[index];
            if (segment == null) continue;

            // The live Naga update follows each segment from its predecessor at roughly two-block spacing.
            // Recreate one deterministic resting curve without running AI, collision, particles or world ticks.
            double yaw = naga.rotationYaw + 180.0D + Math.sin(index * 0.42D) * 16.0D;
            double radians = Math.toRadians(yaw);
            double previousX = x;
            double previousZ = z;
            x += -Math.sin(radians) * 1.72D;
            z += Math.cos(radians) * 1.72D;
            y = naga.posY + 0.35D + Math.sin(index * 0.55D) * 0.12D;
            float segmentYaw = (float) Math.toDegrees(Math.atan2(z - previousZ, x - previousX)) + 90.0F;
            segment.setLocationAndAngles(x, y, z, segmentYaw, 0.0F);
            EntityPortraitSession.freezePartEntity(segment);
            declared.add(segment);
            Render renderer = CompositeSubjectAdapter.findExplicitRenderer(renderManager, segment);
            if (renderer != null) renderable.add(new Part(segment, renderer));
        }
        boolean ready = !renderable.isEmpty();
        String diagnostic = ready ? "Twilight Forest Naga resting chain prepared"
            : "Naga segments have no explicit renderer";
        WikiShot.LOG.info(
            "Twilight Forest Naga prepared: declaredSegments={}, renderableSegments={}, layout={}",
            declared.size(),
            renderable.size(),
            diagnostic);
        return new Prepared(declared, renderable, ready, diagnostic);
    }

    private static Prepared prepareHydra(Entity hydra, RenderManager renderManager)
        throws ReflectiveOperationException {
        orientHydraForPortrait(hydra);
        Object containers = readField(hydra, "hc");
        int available = containers == null ? 0 : Array.getLength(containers);
        if (available < ACTIVE_HYDRA_HEADS) {
            return new Prepared(
                new ArrayList<Entity>(),
                new ArrayList<Part>(),
                false,
                "Hydra does not expose its three active head containers");
        }

        ClassLoader loader = hydra.getClass()
            .getClassLoader();
        Class<?> headClass = Class.forName(HYDRA_HEAD, true, loader);
        Constructor<?> headConstructor = headClass
            .getConstructor(hydra.getClass(), String.class, float.class, float.class);
        List<Entity> declared = new ArrayList<>();
        List<Part> renderable = new ArrayList<>();
        for (int index = 0; index < ACTIVE_HYDRA_HEADS; index++) {
            Object container = Array.get(containers, index);
            Field headField = publicField(container.getClass(), "headEntity");
            Entity head = (Entity) headField.get(container);
            if (head == null) {
                head = (Entity) headConstructor.newInstance(hydra, "head" + index, 3.0F, 3.0F);
                headField.set(container, head);
            }

            invokeDeclared(container, "setHeadPosition");
            poseHydraHead(hydra, head, index);
            // The native method lays every neck segment between its fixed body anchor and headEntity.
            // Call it after applying the portrait pose so the neck cannot retain the tall combat-idle layout.
            invokeDeclared(container, "setNeckPosition");
            if (head instanceof EntityLivingBase livingHead) {
                livingHead.renderYawOffset = head.rotationYaw;
                livingHead.rotationYawHead = head.rotationYaw;
            }
            EntityPortraitSession.freezePartEntity(head);
            WikiShot.LOG.debug(
                "Twilight Forest Hydra portrait head: index={}, position=({},{},{}), yaw={}, pitch={}",
                index,
                head.posX,
                head.posY,
                head.posZ,
                head.rotationYaw,
                head.rotationPitch);
            declared.add(head);
            Render renderer = CompositeSubjectAdapter.findExplicitRenderer(renderManager, head);
            if (renderer != null) renderable.add(new Part(head, renderer));

            Object neckArray = invokePublic(container, "getNeckArray");
            if (neckArray != null && neckArray.getClass()
                .isArray()) {
                int neckCount = Array.getLength(neckArray);
                for (int neckIndex = 0; neckIndex < neckCount; neckIndex++) {
                    Object value = Array.get(neckArray, neckIndex);
                    if (value instanceof Entity neck) {
                        EntityPortraitSession.freezePartEntity(neck);
                        declared.add(neck);
                    }
                }
            }
        }
        boolean ready = renderable.size() == ACTIVE_HYDRA_HEADS;
        String diagnostic = ready ? "Twilight Forest Hydra trident portrait pose prepared"
            : "Hydra head renderers missing: " + renderable.size() + "/" + ACTIVE_HYDRA_HEADS;
        WikiShot.LOG.info(
            "Twilight Forest Hydra prepared: declaredParts={}, renderableHeads={}, layout={}",
            declared.size(),
            renderable.size(),
            diagnostic);
        return new Prepared(declared, renderable, ready, diagnostic, 180.0F);
    }

    private static void orientHydraForPortrait(Entity hydra) {
        // TF's Hydra model uses the opposite useful portrait side from ordinary living entities. Rotate the whole
        // subject instead of turning only its heads; this keeps heads, body, tail and native neck anchors coherent.
        hydra.prevRotationYaw = hydra.rotationYaw = 0.0F;
        if (hydra instanceof EntityLivingBase livingHydra) {
            livingHydra.prevRenderYawOffset = livingHydra.renderYawOffset = 0.0F;
            livingHydra.prevRotationYawHead = livingHydra.rotationYawHead = 0.0F;
        }
    }

    private static void poseHydraHead(Entity hydra, Entity head, int index) {
        double radians = Math.toRadians(hydra.rotationYaw);
        double forwardX = -Math.sin(radians);
        double forwardZ = Math.cos(radians);
        double rightX = forwardZ;
        double rightZ = -forwardX;
        double lateral = index == 0 ? 0.0D : index == 1 ? -HYDRA_SIDE_HEAD_SPREAD : HYDRA_SIDE_HEAD_SPREAD;
        double forward = index == 0 ? HYDRA_CENTER_HEAD_FORWARD : HYDRA_SIDE_HEAD_FORWARD;
        double height = index == 0 ? HYDRA_CENTER_HEAD_HEIGHT : HYDRA_SIDE_HEAD_HEIGHT;
        float yawOffset = index == 0 ? 0.0F : index == 1 ? HYDRA_SIDE_HEAD_FAN : -HYDRA_SIDE_HEAD_FAN;
        float yaw = hydra.rotationYaw + yawOffset;

        // A module-owned still pose is more predictable than TF's combat state machine. Arrange the three heads
        // as a trident: the center prong is high and forward, while the side prongs are lower and spread evenly.
        // The native container subsequently connects every neck segment to these endpoints.
        head.setPosition(
            hydra.posX + forwardX * forward + rightX * lateral,
            hydra.posY + height,
            hydra.posZ + forwardZ * forward + rightZ * lateral);
        head.prevRotationYaw = head.rotationYaw = yaw;
        head.prevRotationPitch = head.rotationPitch = 0.0F;
    }

    private static Object readField(Object target, String name) throws ReflectiveOperationException {
        return publicField(target.getClass(), name).get(target);
    }

    private static Field publicField(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object invokePublic(Object target, String name) throws ReflectiveOperationException {
        Method method = target.getClass()
            .getMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static Object invokeDeclared(Object target, String name) throws ReflectiveOperationException {
        Method method = target.getClass()
            .getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }
}

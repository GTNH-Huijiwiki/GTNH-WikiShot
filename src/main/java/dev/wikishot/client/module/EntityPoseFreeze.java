package dev.wikishot.client.module;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;

/**
 * Copies an entity's current pose onto the previous-tick pose a renderer interpolates from.
 *
 * <p>
 * Every {@code Render} in 1.7.10 blends between a {@code prev*} field and its current counterpart using the
 * frame's partial tick. An entity that has just been rebuilt from NBT has current values and no history, so
 * without this the first drawn frame blends against a zero and the model slides, spins or faces the wrong way
 * until something ticks it — and in a preview nothing ever does.
 * </p>
 *
 * <p>
 * Making the two equal turns every such interpolation into the identity, which is what makes a frozen scene draw
 * the same on the first frame, the thousandth, and in the exported PNG.
 * </p>
 *
 * <p>
 * Shared by the portrait module and the region module because it is the same problem in both, and because the
 * region path must not depend on a <em>session</em> of another module to get it.
 * </p>
 */
final class EntityPoseFreeze {

    /**
     * Ticks a rebuilt entity is told it has lived.
     *
     * <p>
     * Not captured data: vanilla does not persist {@code ticksExisted}, so a rebuilt entity starts at zero
     * whatever it was doing in the world. Zero is not neutral — several renderers fade, scale or hide a model
     * during its first ticks — so a small settled value is chosen instead, and the same one both modules have
     * always used.
     * </p>
     */
    static final int SETTLED_TICKS = 40;

    private EntityPoseFreeze() {}

    /** Freezes interpolation without moving the entity from wherever it currently is. */
    static void freeze(Entity entity) {
        entity.prevPosX = entity.posX;
        entity.prevPosY = entity.posY;
        entity.prevPosZ = entity.posZ;
        entity.lastTickPosX = entity.posX;
        entity.lastTickPosY = entity.posY;
        entity.lastTickPosZ = entity.posZ;
        entity.prevRotationYaw = entity.rotationYaw;
        entity.prevRotationPitch = entity.rotationPitch;
        entity.ticksExisted = SETTLED_TICKS;
        if (entity instanceof EntityLivingBase) {
            EntityLivingBase living = (EntityLivingBase) entity;
            // Body yaw is separate from head yaw and orients the whole model; swing and limb swing drive the
            // walk and attack poses. All four interpolate, so all four have to agree with themselves.
            living.prevRenderYawOffset = living.renderYawOffset;
            living.prevRotationYawHead = living.rotationYawHead;
            living.prevLimbSwingAmount = living.limbSwingAmount;
            living.prevSwingProgress = living.swingProgress;
        }
    }
}

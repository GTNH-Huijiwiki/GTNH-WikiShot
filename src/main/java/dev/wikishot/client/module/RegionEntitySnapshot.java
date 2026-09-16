package dev.wikishot.client.module;

import net.minecraft.nbt.NBTTagCompound;

/**
 * One captured entity, stored as NBT and nothing else.
 *
 * <p>
 * The same shape as {@link RegionTileEntitySnapshot} and for the same reason: a snapshot that held a live
 * {@code Entity} would hold its {@code worldObj}, and through it a chunk, a dimension and everything the server
 * thread is still mutating. What is kept here is the compound the entity wrote for itself, so deleting, moving or
 * killing the original changes nothing.
 * </p>
 *
 * <p>
 * The compound is the vanilla persistence format, produced by {@code Entity.writeToNBTOptional} and consumed by
 * {@code EntityList.createEntityFromNBT}. That matters for mounts: {@code writeToNBT} stores the entity's vehicle
 * under {@code Riding}, recursively, so one compound carries a whole riding chain and
 * {@link RegionEntityCapture} never has to reassemble one by hand.
 * </p>
 */
final class RegionEntitySnapshot {

    /** The registry id {@code EntityList} resolves, kept out of the compound for logging and diagnostics. */
    final String entityId;
    /** Class name at capture time. Only ever used in messages; reconstruction goes through the registry id. */
    final String capturedClass;
    final double x;
    final double y;
    final double z;
    /** True when the entity's own position was inside the selection body rather than only intersecting it. */
    final boolean insideSelection;
    private final NBTTagCompound nbt;

    RegionEntitySnapshot(String entityId, String capturedClass, double x, double y, double z, boolean insideSelection,
        NBTTagCompound nbt) {
        this.entityId = entityId;
        this.capturedClass = capturedClass;
        this.x = x;
        this.y = y;
        this.z = z;
        this.insideSelection = insideSelection;
        this.nbt = (NBTTagCompound) nbt.copy();
    }

    /** A private copy, so a restore can never write back into the snapshot. */
    NBTTagCompound copyNbt() {
        return (NBTTagCompound) nbt.copy();
    }

    /** True when this compound carries a vehicle, and therefore a riding chain to walk on restore. */
    boolean hasMount() {
        return nbt.hasKey("Riding", 10);
    }

    @Override
    public String toString() {
        return entityId + " ("
            + capturedClass
            + ") at "
            + String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", x, y, z);
    }
}

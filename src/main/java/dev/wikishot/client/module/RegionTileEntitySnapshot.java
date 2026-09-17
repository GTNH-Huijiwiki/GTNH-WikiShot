package dev.wikishot.client.module;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/** Immutable serialized TileEntity state. Each render session creates its own mutable TileEntity copy. */
final class RegionTileEntitySnapshot {

    final BlockPosition position;
    final boolean selectedContent;
    private final NBTTagCompound nbt;
    /**
     * Client render state the tile does not persist, and the adapter that encoded it.
     *
     * <p>
     * Null for almost every tile. It is only non-null for the handful of mods whose renderer reads state the server
     * computed and sent in a packet, which {@code writeToNBT} therefore never sees; see {@link TransientRenderState}
     * for why that case cannot be rebuilt after load the way {@link SnapshotStatePreparation} rebuilds the others.
     * The bytes are the mod's own encoding and are never interpreted here.
     * </p>
     */
    private final String transientAdapterId;
    private final byte[] transientState;

    RegionTileEntitySnapshot(BlockPosition position, boolean selectedContent, NBTTagCompound nbt,
        TransientRenderState.Captured captured) {
        this.position = position;
        this.selectedContent = selectedContent;
        this.nbt = (NBTTagCompound) nbt.copy();
        this.transientAdapterId = captured == null ? null : captured.adapterId;
        this.transientState = captured == null ? null : captured.state.clone();
    }

    TileEntity createCopy() {
        TileEntity copy = TileEntity.createAndLoadEntity((NBTTagCompound) nbt.copy());
        if (copy == null) {
            throw new IllegalStateException(
                "TileEntity factory rejected snapshot id=" + nbt.getString("id") + " at " + position);
        }
        // After the NBT half of the tile exists, and before anything draws it: a failing adapter costs this one
        // tile its connections and leaves the copy otherwise intact.
        if (transientAdapterId != null) {
            TransientRenderState.Registry.restore(copy, transientAdapterId, transientState);
        }
        return copy;
    }

    String tileEntityId() {
        return nbt.getString("id");
    }
}

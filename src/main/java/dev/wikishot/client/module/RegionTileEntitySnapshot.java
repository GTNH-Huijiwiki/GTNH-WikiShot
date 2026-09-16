package dev.wikishot.client.module;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/** Immutable serialized TileEntity state. Each render session creates its own mutable TileEntity copy. */
final class RegionTileEntitySnapshot {

    final BlockPosition position;
    final boolean selectedContent;
    private final NBTTagCompound nbt;

    RegionTileEntitySnapshot(BlockPosition position, boolean selectedContent, NBTTagCompound nbt) {
        this.position = position;
        this.selectedContent = selectedContent;
        this.nbt = (NBTTagCompound) nbt.copy();
    }

    TileEntity createCopy() {
        TileEntity copy = TileEntity.createAndLoadEntity((NBTTagCompound) nbt.copy());
        if (copy == null) {
            throw new IllegalStateException(
                "TileEntity factory rejected snapshot id=" + nbt.getString("id") + " at " + position);
        }
        return copy;
    }

    String tileEntityId() {
        return nbt.getString("id");
    }
}

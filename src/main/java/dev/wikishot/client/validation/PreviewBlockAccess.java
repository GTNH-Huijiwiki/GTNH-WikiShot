package dev.wikishot.client.validation;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;

final class PreviewBlockAccess implements IBlockAccess {

    static final class Entry {

        final int x;
        final int y;
        final int z;
        final Block block;
        final int metadata;

        Entry(int x, int y, int z, Block block, int metadata) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.block = block;
            this.metadata = metadata;
        }
    }

    private static final int FULL_BRIGHTNESS = 0x00F000F0;

    private final Map<Position, Entry> blocks = new HashMap<>();

    void put(Entry entry) {
        blocks.put(new Position(entry.x, entry.y, entry.z), entry);
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        Entry entry = blocks.get(new Position(x, y, z));
        return entry == null ? Blocks.air : entry.block;
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return null;
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minimumBlockLight) {
        return FULL_BRIGHTNESS;
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        Entry entry = blocks.get(new Position(x, y, z));
        return entry == null ? 0 : entry.metadata;
    }

    @Override
    public int isBlockProvidingPowerTo(int x, int y, int z, int direction) {
        return 0;
    }

    @Override
    public boolean isAirBlock(int x, int y, int z) {
        return getBlock(x, y, z).isAir(this, x, y, z);
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return BiomeGenBase.plains;
    }

    @Override
    public int getHeight() {
        return 256;
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return false;
    }

    @Override
    public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean defaultValue) {
        Block block = getBlock(x, y, z);
        return block != Blocks.air && block.isSideSolid(this, x, y, z, side);
    }

    private static final class Position {

        private final int x;
        private final int y;
        private final int z;

        private Position(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Position)) return false;
            Position position = (Position) other;
            return x == position.x && y == position.y && z == position.z;
        }

        @Override
        public int hashCode() {
            int result = x;
            result = 31 * result + y;
            result = 31 * result + z;
            return result;
        }
    }
}

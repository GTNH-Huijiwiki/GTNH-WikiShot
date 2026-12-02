package dev.wikishot.client.module;

import net.minecraft.block.Block;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;

/**
 * The seven four-bit light values a captured cell can report. The two lightmap channels keep their vanilla positions.
 */
final class RegionLightSample {

    private static final int LIGHTMAP_MASK = 0x00F000F0;
    private static final int SAVED_BLOCK_SHIFT = 0;
    private static final int SAVED_SKY_SHIFT = 8;
    private static final int DIRECT_SHIFT = 12;
    private static final int NEIGHBOR_SHIFT = 16;
    private static final int FULL_SHIFT = 24;
    static final int FULL_BRIGHT = uniform(15, 15, 0);

    private RegionLightSample() {}

    static int capture(World world, Block block, int x, int y, int z) {
        int lightmap = world.getLightBrightnessForSkyBlocks(x, y, z, 0);
        int savedSky = world.getSavedLightValue(EnumSkyBlock.Sky, x, y, z);
        int savedBlock = world.getSavedLightValue(EnumSkyBlock.Block, x, y, z);
        // Empty chunk sections under a roof can report zero saved sky and full daylight through the scalar API.
        int direct = world.getBlockLightValue_do(x, y, z, false);
        int full = world.getFullBlockLightValue(x, y, z);
        // Only neighbor-brightness blocks (e.g. stairs) make vanilla's scalar lookup visit five other cells.
        int neighbor = block.getUseNeighborBrightness() ? world.getBlockLightValue(x, y, z) : direct;
        return pack(lightmap, savedSky, savedBlock, direct, neighbor, full);
    }

    static int uniform(int sky, int block, int skyReduction) {
        int direct = Math.max(block, sky - skyReduction);
        return pack(sky << 20 | block << 4, sky, block, direct, direct, Math.max(sky, block));
    }

    private static int pack(int lightmap, int savedSky, int savedBlock, int direct, int neighbor, int full) {
        int sample = lightmap & LIGHTMAP_MASK;
        sample |= (savedBlock & 15) << SAVED_BLOCK_SHIFT;
        sample |= (savedSky & 15) << SAVED_SKY_SHIFT;
        sample |= (direct & 15) << DIRECT_SHIFT;
        sample |= (neighbor & 15) << NEIGHBOR_SHIFT;
        sample |= (full & 15) << FULL_SHIFT;
        return sample;
    }

    static int lightmap(int sample) {
        return sample & LIGHTMAP_MASK;
    }

    static int saved(int sample, EnumSkyBlock type) {
        return (sample >>> (type == EnumSkyBlock.Sky ? SAVED_SKY_SHIFT : SAVED_BLOCK_SHIFT)) & 15;
    }

    static int scalar(int sample, boolean useNeighborBrightness) {
        return (sample >>> (useNeighborBrightness ? NEIGHBOR_SHIFT : DIRECT_SHIFT)) & 15;
    }

    static int full(int sample) {
        return (sample >>> FULL_SHIFT) & 15;
    }
}

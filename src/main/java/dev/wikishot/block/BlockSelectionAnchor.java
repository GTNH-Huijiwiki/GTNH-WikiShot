package dev.wikishot.block;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;

/**
 * A bright, throwaway marker block used to mark selection corners that would otherwise be air.
 *
 * <p>
 * The whole point of the block is to give the player something solid to click with the selection wand at a corner
 * that is empty in the real world. It exists only in the real world: {@link WikiShotBlocks#isSelectionAnchor(Block)}
 * is the single predicate {@code RegionPreflight} and {@code RegionSnapshot} use to normalise every anchor cell to
 * plain air, so an anchor never reaches a preview, an export, a face-culling decision or an AO computation.
 * </p>
 *
 * <p>
 * Everything about the block is chosen so it cannot disturb the world it is dropped into: it has no TileEntity, no
 * random tick, no redstone behaviour, no light emission and zero light opacity. It is a full cube so it is trivial
 * to aim at and to remove, and hardness zero means a single left click clears it once the player puts the wand
 * away.
 * </p>
 */
final class BlockSelectionAnchor extends Block {

    BlockSelectionAnchor() {
        super(Material.cloth);
        setBlockName("wikishot.selection_anchor");
        setBlockTextureName("minecraft:wool_colored_lime");
        setCreativeTab(CreativeTabs.tabTools);
        setHardness(0.0F);
        setResistance(0.0F);
        setStepSound(soundTypeCloth);
        setLightOpacity(0);
    }

    /**
     * A marker must not behave like a solid neighbour in the real world either: returning false keeps
     * {@code shouldSideBeRendered} from culling the faces of the blocks it is leant against, and it is what makes
     * the zero light opacity self-consistent.
     */
    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    /**
     * The block has a single state, so it always drops itself at metadata zero regardless of how it was placed.
     */
    @Override
    public int damageDropped(int metadata) {
        return 0;
    }
}

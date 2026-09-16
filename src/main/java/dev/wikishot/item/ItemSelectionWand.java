package dev.wikishot.item;

import java.util.List;

import net.minecraft.client.resources.I18n;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Marker item for the selection interaction handler. */
final class ItemSelectionWand extends Item {

    ItemSelectionWand() {
        setUnlocalizedName("wikishot.selection_wand");
        setTextureName("minecraft:blaze_rod");
        setCreativeTab(CreativeTabs.tabTools);
        setMaxStackSize(1);
        setNoRepair();
    }

    @Override
    public boolean onBlockStartBreak(ItemStack stack, int x, int y, int z, EntityPlayer player) {
        // PlayerInteractEvent normally cancels the click immediately. This is a final guard against harvesting.
        return true;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        // PlayerInteractEvent owns point selection; returning true also prevents block activation if another mod
        // changes event ordering.
        return true;
    }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public void addInformation(ItemStack stack, EntityPlayer player, List tooltip, boolean advanced) {
        tooltip.add(I18n.format("item.wikishot.selection_wand.tooltip.left"));
        tooltip.add(I18n.format("item.wikishot.selection_wand.tooltip.right"));
    }
}

package dev.wikishot.client.module;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.DamageSource;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;

import com.mojang.authlib.GameProfile;

/**
 * The actor a structure build is performed as.
 *
 * <p>
 * Both placement paths need one. {@code ItemBlock.onItemUse} asks whether the player may edit the position and
 * then hands the player to {@code onBlockPlacedBy}; StructureLib's survival build carries an actor through
 * {@code ISurvivalBuildEnvironment} and uses it for the same permission check. There is no way to build a
 * structure without one, and the real client player must never be used: it belongs to the live world, it has a
 * real inventory, and mods legitimately react to it.
 * </p>
 *
 * <p>
 * This player exists only inside a {@link MultiblockPreviewWorld}, is never added to it, never ticks, never
 * receives chat, and cannot be attacked or killed. {@code allowEdit} is the one capability it needs: it is what
 * makes {@code canPlayerEdit} return true without consulting spawn protection or a world border that do not
 * exist here.
 * </p>
 */
final class MultiblockPreviewPlayer extends EntityPlayer {

    private static final GameProfile PROFILE = new GameProfile(
        java.util.UUID.nameUUIDFromBytes("WikiShotPreview".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
        "WikiShotPreview");

    MultiblockPreviewPlayer(World world) {
        super(world, PROFILE);
        this.capabilities.allowEdit = true;
        this.capabilities.isCreativeMode = true;
        this.capabilities.disableDamage = true;
        this.setPosition(0.5D, 65.0D, 0.5D);
    }

    @Override
    public void addChatMessage(IChatComponent message) {}

    @Override
    public boolean canCommandSenderUseCommand(int permissionLevel, String command) {
        return true;
    }

    @Override
    public ChunkCoordinates getPlayerCoordinates() {
        return new ChunkCoordinates(0, 65, 0);
    }

    @Override
    public void addChatComponentMessage(IChatComponent message) {}

    @Override
    public void addStat(net.minecraft.stats.StatBase statistic, int amount) {}

    @Override
    public void openGui(Object mod, int id, World world, int x, int y, int z) {}

    @Override
    public boolean isEntityInvulnerable() {
        return true;
    }

    @Override
    public boolean canAttackPlayer(EntityPlayer other) {
        return false;
    }

    @Override
    public void onDeath(DamageSource source) {}

    @Override
    public void onUpdate() {}

    @Override
    public void addMovementStat(double deltaX, double deltaY, double deltaZ) {}
}

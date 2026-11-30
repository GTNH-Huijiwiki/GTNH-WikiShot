package dev.wikishot.client.module;

import net.minecraft.tileentity.TileEntity;

import org.lwjgl.opengl.GL11;

/**
 * Draws an effect larger where a picture would otherwise hardly show it.
 *
 * <p>
 * Only GregTech's black hole needs this. In the game it is about four blocks across and seen from the ground through
 * the machine's front opening; from the preview's raised angle the casing spikes that point at it cover most of it. The
 * preview draws it at twice the size, which is a choice of presentation, not the game's. It stays where it is in depth:
 * blocks in front of it still cover it.
 * </p>
 */
final class CarrierEmphasis implements AutoCloseable {

    private static final String BLACK_HOLE = "gregtech.common.tileentities.render.RenderingTileEntityBlackhole";
    private static final double BLACK_HOLE_SCALE = 2.0D;

    private final boolean applied;

    private CarrierEmphasis(boolean applied) {
        this.applied = applied;
    }

    /** For the effect drawn around these model coordinates; most TileEntities are left as they are. */
    static CarrierEmphasis of(TileEntity tile, double x, double y, double z) {
        if (!BLACK_HOLE.equals(
            tile.getClass()
                .getName()))
            return new CarrierEmphasis(false);
        GL11.glPushMatrix();
        GL11.glTranslated(x, y, z);
        GL11.glScaled(BLACK_HOLE_SCALE, BLACK_HOLE_SCALE, BLACK_HOLE_SCALE);
        GL11.glTranslated(-x, -y, -z);
        return new CarrierEmphasis(true);
    }

    @Override
    public void close() {
        if (applied) GL11.glPopMatrix();
    }
}

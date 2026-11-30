package dev.wikishot.client.gui.contract;

import java.util.function.Supplier;

import net.minecraft.world.World;

/**
 * The block data behind a prepared subject: a world that answers for the structure, and the inclusive box inside it.
 *
 * <p>
 * The world belongs to the session that handed it out and is only valid while that session is open.
 * </p>
 */
public final class StructureCapture {

    public final World world;
    public final int minimumX;
    public final int minimumY;
    public final int minimumZ;
    public final int maximumX;
    public final int maximumY;
    public final int maximumZ;

    private final Supplier<CaptureEnvironment> environment;

    public StructureCapture(World world, int minimumX, int minimumY, int minimumZ, int maximumX, int maximumY,
        int maximumZ, Supplier<CaptureEnvironment> environment) {
        if (world == null || environment == null) {
            throw new IllegalArgumentException("Structure capture world and environment are required");
        }
        this.environment = environment;
        this.world = world;
        this.minimumX = minimumX;
        this.minimumY = minimumY;
        this.minimumZ = minimumZ;
        this.maximumX = maximumX;
        this.maximumY = maximumY;
        this.maximumZ = maximumZ;
    }

    /**
     * Sets up whatever the session's renderers need beyond the world itself while geometry is being recorded. The
     * result must be closed when recording ends.
     */
    public CaptureEnvironment enterEnvironment() {
        return environment.get();
    }
}

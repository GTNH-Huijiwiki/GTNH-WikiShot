package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.biome.BiomeGenBase;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * The immutable block data a single render session draws.
 *
 * <p>
 * This is the seam that lets one renderer serve two very different producers. {@link RegionSnapshot} implements
 * it over a cuboid captured from the live world; {@link SyntheticBlockScene} implements it over a scene a module
 * assembled itself. Everything downstream — {@link RegionBlockAccess}, {@link RegionSnapshotWorld} and
 * {@link RegionRenderSession} — reads only this interface, so neither producer needs a renderer of its own and
 * neither can drift away from the other's face culling, translucency sorting, lighting or TESR isolation.
 * </p>
 *
 * <p>
 * Coordinates are the producer's own. A scene declares an inclusive <em>content</em> box, which is what gets
 * drawn, and may answer for a one-block halo around it, which is what neighbour-sensitive rules read. The
 * renderer translates content coordinates to model space by subtracting the content minimum, so
 * {@link #renderBounds()} is already expressed in that translated space.
 * </p>
 *
 * <p>
 * Implementations must be safe to read repeatedly and must not consult the live world at draw time.
 * </p>
 */
interface BlockScene {

    /** Stable identity of the drawn content; used as the session subject id and in every log line. */
    String sceneId();

    /** Dimension the scene's {@link net.minecraft.world.WorldProvider} should be built from. */
    int dimensionId();

    int contentMinimumX();

    int contentMinimumY();

    int contentMinimumZ();

    int contentMaximumX();

    int contentMaximumY();

    int contentMaximumZ();

    Block block(int x, int y, int z);

    /** Nonempty candidates in native draw order. World-dependent air and pass hooks still run before drawing. */
    default List<BlockPosition> previewPositions() {
        List<BlockPosition> positions = new ArrayList<>();
        for (int y = contentMinimumY(); y <= contentMaximumY(); y++) {
            for (int z = contentMinimumZ(); z <= contentMaximumZ(); z++) {
                for (int x = contentMinimumX(); x <= contentMaximumX(); x++) {
                    Block candidate = block(x, y, z);
                    if (candidate != null && candidate != Blocks.air) positions.add(new BlockPosition(x, y, z));
                }
            }
        }
        return positions;
    }

    int metadata(int x, int y, int z);

    /** The captured lightmap, saved channels and scalar levels of one cell. */
    int lightSample(int x, int y, int z);

    /** Packed sky/block light for rendering, including neighbor brightness, before the lighting profile is applied. */
    default int rawBrightness(int x, int y, int z) {
        return RegionLightSample.lightmap(lightSample(x, y, z));
    }

    int power(int x, int y, int z, int direction);

    BiomeGenBase biome(int x, int z);

    int worldHeight();

    /** Daylight reduction from the captured sky and weather. Synthetic scenes use full daylight. */
    default int skylightSubtracted() {
        return 0;
    }

    long worldTime();

    /**
     * A fixed total world time for renderers that read {@code getTotalWorldTime()}, or {@code -1} to leave the
     * world's inherited total time alone.
     *
     * <p>
     * {@link #worldTime()} is already fixed for every scene, and a snapshot world answers both clock-day and
     * total-time questions from it for most renderers. The total time is separate because it is the one
     * {@code TileEntityBeaconRenderer} scrolls a beam with, and because it is inherited rather than fixed: a
     * snapshot world is built from the live client world's settings, so its total time keeps advancing and a beam
     * drawn twice would scroll to two different offsets.
     * </p>
     *
     * <p>
     * Defaulting to {@code -1} is what keeps this additive: no scene that exists today changes what its
     * renderers see. Only a scene that asks for a frozen clock gets one.
     * </p>
     */
    default long frozenTotalWorldTime() {
        return -1L;
    }

    /** True for the content box and the one-block halo the scene answers for. */
    boolean containsHalo(int x, int y, int z);

    /** True only inside the drawn content box. */
    boolean containsContent(int x, int y, int z);

    List<RegionTileEntitySnapshot> tileEntities();

    /**
     * Entities frozen with the scene, as NBT.
     *
     * <p>
     * Empty by default, which is the honest answer for every producer that has no entities to offer: an
     * assembled machine preview builds its own blocks and never captures a world, so nothing downstream changes
     * for it. Only a captured region overrides this.
     * </p>
     */
    default List<RegionEntitySnapshot> entities() {
        return java.util.Collections.emptyList();
    }

    /** Model-space bounds the camera frames, already relative to the content minimum. */
    Bounds3d renderBounds();

    /** Read-only technical details for the GUI debug drawer. */
    List<String> debugLines();

    /**
     * Called once per frame, before anything is drawn, with the live TileEntity copies the session holds.
     *
     * <p>
     * A captured region has nothing to do here: its TileEntities are restored once and only read afterwards. A
     * synthetic scene uses it to re-apply its frozen state, because several native renderers advance their own
     * TileEntity's animation fields while drawing it. Re-applying before every frame is what keeps two exports
     * taken at the same settings identical instead of drifting with wall-clock time.
     * </p>
     */
    default void prepareFrame(List<TileEntity> contentTileEntities) {}

    /**
     * Called once when a session drawing this scene closes.
     *
     * <p>
     * The counterpart of {@link #prepareFrame}, and defaulted for the same reason: a scene that only holds data has
     * nothing to take back, and every scene that exists today is such a scene. It exists for the ones that register
     * something <em>outside</em> themselves while they are being drawn — a client-side table indexed by world, for
     * instance — because the session owns the world that table is keyed on and is the only thing that knows when
     * that world stops being drawn.
     * </p>
     *
     * <p>
     * Implementations must not throw. A scene that fails to release something has already lost the frame it was
     * drawn in; failing the close would only turn that into a session that cannot be shut.
     * </p>
     */
    default void closeScene() {}
}

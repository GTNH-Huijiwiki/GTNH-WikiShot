package dev.wikishot.client.module;

import java.util.List;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * Drives one machine's native rotor overlay into a requested state, and then reads the result back.
 *
 * <p>
 * Nothing here builds, moves or recolours a block. The whole switch writes two TileEntity fields and calls the
 * machine's own registration entry point, which means a machine turned on and off again has exactly the blocks, the
 * metadata and the NBT it started with — and the same cache key.
 * </p>
 *
 * <p>
 * The block to drive is found by asking each TileEntity for its meta tile entity and testing that against the
 * capability's <em>target</em> type, which is the same question the game's own renderer asks. It is not found by
 * position and not by name: a multiblock's controller is wherever the machine says it is, casings, hatches and buses
 * are all GregTech TileEntities too, and for the rotor-hatch family the block that draws is not the controller at
 * all.
 * </p>
 *
 * <p>
 * Every matching block is driven, not only the first, and one that fails is contained rather than allowed to abandon
 * the rest. A rotor hatch is a part a structure can take more than one of — the GT++ XL turbines keep a list of them
 * — so stopping at the first failure would leave a rotor on one hatch and a blank on the next, and driving only the
 * first would do the same whenever there are two. Both are the kind of wrong picture that still looks plausible,
 * which is why the failures are counted and carried out rather than swallowed.
 * </p>
 *
 * <p>
 * The last step is a read-back. The nine cells are registered into a global table keyed by world instance, and this
 * feature's only possible failure mode is drawing fewer cells than the machine has. So once the blocks have been
 * asked to register, the table is read through the same public entry point GregTech's block renderer uses, and how
 * many of them actually took is reported instead of assumed.
 * </p>
 *
 * <p>
 * The world is deliberately not handed back here. The caller can read it from the session's own TileEntities, and
 * taking it from there means an unexpected failure cannot leave a table written but unattributed — dropping it is
 * the one thing that has to keep working when everything else did not.
 * </p>
 */
final class GtRotorOverlayAdapter {

    private GtRotorOverlayAdapter() {}

    /**
     * What one application did, in the terms the debug drawer reports it — and nothing else.
     *
     * <p>
     * Deliberately only the four things that get shown. A field that nothing reads is worse than no field, because
     * the next person reads it as evidence of something being reported.
     * </p>
     */
    static final class Outcome {

        /** GregTech machine TileEntities the scan looked at, so "not found" can be told from "nothing to look at". */
        final int machines;
        /** How many of those matched the capability and were asked to register. */
        final int targets;
        /**
         * How many of the targets answered in the table afterwards.
         *
         * <p>
         * Below {@link #targets} means some block is drawing nothing, which this feature must never report as
         * success. It is a count of blocks, not of cells: each target is asked about its own centre cell only.
         * </p>
         */
        final int registeredTargets;
        /** Why nothing happened, what went wrong, or {@code ""}. */
        final String note;

        private Outcome(int machines, int targets, int registeredTargets, String note) {
            this.machines = machines;
            this.targets = targets;
            this.registeredTargets = registeredTargets;
            this.note = note;
        }

        private static Outcome skipped(String note) {
            return new Outcome(0, 0, 0, note);
        }
    }

    /**
     * Puts one machine into {@code state}.
     *
     * @param contentTileEntities the session's own TileEntity copies, controller and hatches included
     * @return what happened; never null, and never throws for a machine that could not be driven
     */
    static Outcome apply(GtRotorOverlayCapability capability, GtRotorState requested,
        List<TileEntity> contentTileEntities) {
        if (capability == null) return Outcome.skipped("no rotor capability");
        if (contentTileEntities == null || contentTileEntities.isEmpty()) {
            return Outcome.skipped("no TileEntities");
        }
        GtRotorOverlayAccess access = GtRotorOverlayAccess.resolved();
        if (access == null) return Outcome.skipped(GtRotorOverlayAccess.unavailableReason());
        GtRotorState state = capability.supports(requested) ? requested : capability.defaultState();

        boolean spinning = state == GtRotorState.SPINNING;
        boolean fitted = state != GtRotorState.NONE;
        int machines = 0;
        int targets = 0;
        int registeredTargets = 0;
        int failed = 0;
        String firstFailure = "";
        for (TileEntity tile : contentTileEntities) {
            try {
                if (!access.isMachine(tile)) continue;
                machines++;
                Object machine = access.metaTileEntity(tile);
                if (machine == null) continue;
                if (!capability.holds(machine)) continue;
                targets++;
                // setActive first, then the family's own presence channel, which is the order the two arrive over
                // the wire: the active bit travels in the texture-data byte and is consumed before the machine's own
                // byte is delivered.
                access.setActive(tile, spinning);
                if (capability.needsPresenceField()) {
                    access.setBooleanField(machine, capability.presenceFieldName(), fitted);
                }
                if (capability.needsCustomDataByte()) {
                    // Bit 0 is "a rotor is fitted", bit 1 is the formed flag GregTech sets on the same path. The
                    // running state does not read bit 0 at all — isActive() is tested first — so the two share one
                    // code path.
                    access.onValueUpdate(machine, (byte) (fitted ? 0x3 : 0x2));
                } else {
                    access.onTextureUpdate(machine);
                }
                if (countFaces(access.overlayAt(tile.getWorldObj(), tile.xCoord, tile.yCoord, tile.zCoord)) > 0) {
                    registeredTargets++;
                }
            } catch (RuntimeException | LinkageError perBlockFailure) {
                failed++;
                if (firstFailure.isEmpty()) firstFailure = describe(perBlockFailure);
            }
        }
        if (targets == 0) {
            return new Outcome(machines, 0, 0, noTargetNote(machines, failed, firstFailure));
        }
        return new Outcome(
            machines,
            targets,
            registeredTargets,
            noteFor(targets, registeredTargets, failed, firstFailure));
    }

    /** Drops one world's overlay table. Every cell of every machine registered into that world goes with it. */
    static void unregister(World world) {
        if (world == null) return;
        GtRotorOverlayAccess access = GtRotorOverlayAccess.resolved();
        if (access == null) return;
        access.unregisterWorld(world);
    }

    /** Why no block of this family was found — or, if the scan itself failed, that it did. */
    private static String noTargetNote(int machines, int failed, String firstFailure) {
        if (failed == 0) return "no block of this family among " + machines;
        return failed + " TileEntities threw while being examined (" + firstFailure + ")";
    }

    /** The failure wording for a partial draw, or {@code ""} when every target registered. */
    private static String noteFor(int targets, int registeredTargets, int failed, String firstFailure) {
        if (registeredTargets == targets && failed == 0) return "";
        if (registeredTargets == 0 && failed == 0) return "the overlay table stayed empty";
        StringBuilder note = new StringBuilder().append(registeredTargets)
            .append(" of ")
            .append(targets)
            .append(" blocks registered");
        if (failed > 0) {
            note.append("; ")
                .append(failed)
                .append(" threw (")
                .append(firstFailure)
                .append(')');
        }
        return note.toString();
    }

    /** One throwable in the terms the debug drawer shows it. */
    private static String describe(Throwable failure) {
        String message = failure.getMessage();
        return failure.getClass()
            .getSimpleName() + (message == null || message.isEmpty() ? "" : ": " + message);
    }

    /**
     * How many sides the table holds for one cell.
     *
     * <p>
     * The registration writes one face per cell — the block's own facing — so a registered cell answers one, and a
     * cell that was never registered answers nothing at all because the table has no entry for it.
     * </p>
     */
    private static int countFaces(Object overlays) {
        if (!(overlays instanceof Object[])) return 0;
        int faces = 0;
        for (Object texture : (Object[]) overlays) {
            if (texture != null) faces++;
        }
        return faces;
    }
}

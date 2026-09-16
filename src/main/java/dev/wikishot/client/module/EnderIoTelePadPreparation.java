package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.tileentity.TileEntity;

import dev.wikishot.WikiShot;
import dev.wikishot.selection.BlockPosition;

/**
 * Re-forms Ender IO's 3x3 TelePad inside a region snapshot, without ticking it.
 *
 * <h2>What the mod actually does (Ender IO 2.10.39, read from bytecode)</h2>
 *
 * <ul>
 * <li>{@code TileTelePad} keeps {@code inNetwork}, {@code isMaster} and {@code master} as plain private fields.
 * {@code writeCustomNBT} writes energy, target, {@code targetDim} and {@code redstoneActive} and <em>none</em> of
 * those three; {@code readCustomNBT} reads them back and sets {@code autoUpdate = true}.</li>
 * <li>{@code doUpdate()} sees {@code autoUpdate} on its first tick and calls
 * {@code updateConnectedState(true)}, which is what re-forms the structure.</li>
 * <li>{@code TelePadRenderer.renderWorldBlock} draws {@code renderer.renderStandardBlock(...)} — an ordinary
 * cube — whenever {@code te.inNetwork()} is false, and the full Techne model only when
 * {@code te.isMaster()}; a non-master member of a formed network returns false and draws nothing.</li>
 * <li>{@code TelePadSpecialRenderer} draws the three blades and the glass only when
 * {@code tp.isTravelSource()}, which is {@code isMaster() && inNetwork()}.</li>
 * </ul>
 *
 * <p>
 * So a snapshot that replays NBT and never ticks gets exactly the reported symptom: nine plain blocks, no model,
 * no blades, no glass.
 * </p>
 *
 * <h2>Why {@code updateConnectedState(true)} and not {@code doUpdate()}</h2>
 *
 * <p>
 * {@code doUpdate()} is a machine tick. Besides the one call this stage wants it runs {@code updateRotations()}
 * (the blade animation), creates and pitches a {@code MachineSound}, walks the teleport queue, sets
 * {@code targetDim} from the world provider and sends {@code PacketUpdateCoords} to the server. A preview that
 * called it would animate between frames and talk to the live game.
 * </p>
 *
 * <p>
 * {@code updateConnectedState(boolean)} is {@code public}, and everything it can reach was checked against this
 * world:
 * </p>
 *
 * <ul>
 * <li>{@code getSurroundingCoords()} is the eight cells at the same Y; every lookup is
 * {@code BlockCoord.getTileEntity(world)}, which the snapshot world answers from the map this stage is given.
 * Nothing reads the live world.</li>
 * <li>{@code updateBlock()} is {@code TileEntityEnder.updateBlock()} → {@code World.markBlockForUpdate}, which
 * iterates {@code worldAccesses}. The snapshot world never registers one, so it is a no-op.</li>
 * <li>{@code updateNeighborTEs()} calls {@code Block.onNeighborChange(IBlockAccess, ...)} on non-TelePad
 * neighbours. That Forge hook is empty in {@code Block}, and the world it is handed is the snapshot's.</li>
 * <li>{@code breakNetwork()} is only reachable from {@code updateConnectedState} through
 * {@code if (this.master == this)}, which cannot hold on a freshly loaded tile whose {@code master} is
 * {@code null}. It is never reached here, which matters because it would call
 * {@code travelDestinations.remove(...)} on the live controller.</li>
 * <li>{@code formNetwork()} ends with
 * {@code TravelController.instance.travelDestinations.put(dimensionId, location)} — the one genuine escape from
 * the snapshot into live client state. It is a {@code SetMultimap} keyed by the real dimension id with the real
 * coordinates, so in the ordinary case the live TelePad has already registered the identical entry and the put
 * is idempotent; but a region imported from a pad that has since been broken would leave a phantom travel
 * destination behind. {@code TravelDestinationGuard} can record the multimap before the rebuild and remove
 * exactly the entries the rebuild added, but it is <strong>switched off</strong>: WikiShot is a screenshot tool
 * and the live game's travel network is explicitly out of its scope, so paying reflection and a log line every
 * import to protect something we do not promise is not worth it. See {@link #GUARD_LIVE_TRAVEL_DESTINATIONS}.</li>
 * </ul>
 *
 * <h2>Which tile becomes the master</h2>
 *
 * <p>
 * Not a choice this class makes. {@code updateConnectedState} only forms when four <em>orthogonal</em> neighbours
 * are un-networked TelePads ({@code Util.getDirFromOffset} returns {@code UNKNOWN} for the diagonals, so the
 * {@code EnumSet} can only reach four from the orthogonals), and {@code formNetwork()} additionally requires all
 * <em>eight</em> surrounding cells to be TelePads. In a 3x3 exactly one cell satisfies that: the centre. This
 * class picks the same cell in advance, purely so that the decision is made in a stable order rather than in
 * {@code LinkedHashMap} order, and so that a clipped selection can be refused before any mod code runs.
 * </p>
 *
 * <p>
 * Candidates are drawn from {@link SnapshotStatePreparation.Context#selectedContent} only. A selection that
 * caught part of a pad has fewer than nine content cells, no cell has eight content neighbours, no centre is
 * found and nothing is called — the pad keeps its un-formed appearance, which is the safe degradation. The halo
 * ring stays readable for face culling, as it is for every other block, but it does not make a structure look
 * complete.
 * </p>
 *
 * <p>
 * No private field is written. The invariants that make a network valid — {@code master} pointing at one tile,
 * {@code isMaster} set on that tile alone, {@code inNetwork} set on all nine, and the travel destination
 * bookkeeping — are the mod's own and are established by the mod's own code.
 * </p>
 */
final class EnderIoTelePadPreparation implements SnapshotStatePreparation {

    static final String ID = "enderio-telepad";
    static final String TELE_PAD_CLASS = "crazypants.enderio.teleport.telepad.TileTelePad";
    private static final String TRAVEL_CONTROLLER_CLASS = "crazypants.enderio.teleport.TravelController";
    /** The eight cells {@code TileTelePad.getSurroundingCoords()} looks at: same Y, the ring around the centre. */
    private static final int STRUCTURE_MEMBERS = 9;
    /**
     * Whether to withdraw the travel destination {@code formNetwork()} registers in the live client.
     *
     * <p>
     * Off. WikiShot renders wiki images; it is not meant to be run in a world someone is actually playing, so a
     * snapshot leaving one extra entry in {@code TravelController.instance.travelDestinations} is not a defect
     * this tool owns. {@link TravelDestinationGuard} is kept, working and covered by a regression, because the
     * decision could go the other way for some future adapter whose side effect is not this cheap to accept;
     * flipping this constant is the whole change.
     * </p>
     */
    private static final boolean GUARD_LIVE_TRAVEL_DESTINATIONS = false;

    private final String telePadClassName;
    private final String travelControllerClassName;

    EnderIoTelePadPreparation() {
        this(TELE_PAD_CLASS, TRAVEL_CONTROLLER_CLASS);
    }

    /** Package-private so a regression can point it at a class name that is deliberately absent. */
    EnderIoTelePadPreparation(String telePadClassName, String travelControllerClassName) {
        this.telePadClassName = telePadClassName;
        this.travelControllerClassName = travelControllerClassName;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Report prepare(Context context) {
        Access access = Access.resolve(telePadClassName);
        if (!access.available) return Report.skipped(ID, access.reason);

        List<BlockPosition> candidates = new ArrayList<>();
        for (BlockPosition position : context.selectedContent) {
            TileEntity tileEntity = context.contentTileEntity(position);
            if (tileEntity != null && access.telePad.isInstance(tileEntity)) candidates.add(position);
        }
        if (candidates.isEmpty()) return new Report(ID, 0, 0, 0, 0, 0, "");
        // Stable, coordinate-derived order. The map this came from is insertion-ordered by capture order, which
        // is a property of the scan and not of the structure; sorting makes the choice reproducible.
        Collections.sort(candidates, POSITION_ORDER);
        Set<BlockPosition> content = new HashSet<>(candidates);

        List<BlockPosition> centres = new ArrayList<>();
        for (BlockPosition position : candidates) {
            if (hasCompleteRing(content, position)) centres.add(position);
        }
        if (centres.isEmpty()) {
            return new Report(
                ID,
                candidates.size(),
                0,
                0,
                0,
                0,
                "no complete 3x3 inside the selection; left un-formed");
        }

        TravelDestinationGuard guard = GUARD_LIVE_TRAVEL_DESTINATIONS
            ? TravelDestinationGuard.open(travelControllerClassName)
            : TravelDestinationGuard.disabled();
        int formed = 0;
        int failures = 0;
        List<String> detail = new ArrayList<>();
        try {
            for (BlockPosition centre : centres) {
                TileEntity tileEntity = context.tileEntities.get(centre);
                if (tileEntity == null) continue;
                try {
                    if (access.inNetwork(tileEntity)) continue;
                    access.updateConnectedState(tileEntity);
                    if (access.inNetwork(tileEntity) && access.isMaster(tileEntity)) {
                        formed++;
                    } else {
                        detail.add("centre " + centre + " did not form");
                    }
                } catch (RuntimeException | LinkageError failure) {
                    failures++;
                    WikiShot.LOG.error(
                        "Ender IO TelePad rebuild failed: subject={}, stage=prepare-telepad, pos={}",
                        context.sceneId,
                        centre,
                        failure);
                }
            }
        } finally {
            guard.close();
        }

        int masters = 0;
        int members = 0;
        for (BlockPosition position : candidates) {
            TileEntity tileEntity = context.tileEntities.get(position);
            if (tileEntity == null) continue;
            try {
                if (access.inNetwork(tileEntity)) members++;
                if (access.isMaster(tileEntity)) masters++;
            } catch (RuntimeException | LinkageError failure) {
                failures++;
            }
        }
        if (masters != formed || members != formed * STRUCTURE_MEMBERS) {
            detail.add(
                "unexpected shape: expected " + formed + " master(s) and " + formed * STRUCTURE_MEMBERS + " member(s)");
        }
        if (guard.removed > 0) detail.add("withdrew " + guard.removed + " live travel destination(s)");
        if (guard.reason != null) detail.add("travel destination guard unavailable: " + guard.reason);
        return new Report(ID, candidates.size(), formed, masters, members, failures, join(detail));
    }

    /** True when all eight same-Y neighbours are also content TelePads, i.e. this is the centre of a full 3x3. */
    private static boolean hasCompleteRing(Set<BlockPosition> content, BlockPosition centre) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (!content.contains(new BlockPosition(centre.x + dx, centre.y, centre.z + dz))) return false;
            }
        }
        return true;
    }

    private static final Comparator<BlockPosition> POSITION_ORDER = (left, right) -> {
        int y = Integer.compare(left.y, right.y);
        if (y != 0) return y;
        int z = Integer.compare(left.z, right.z);
        return z != 0 ? z : Integer.compare(left.x, right.x);
    };

    private static String join(List<String> parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (text.length() > 0) text.append("; ");
            text.append(part);
        }
        return text.toString();
    }

    /**
     * The reflective handles, resolved once per class name and cached, success or failure alike.
     *
     * <p>
     * Ender IO is optional: WikiShot compiles and runs without it, so the class is reached by name. Resolution
     * is cached because it happens per session and a missing mod must not cost a class-loading attempt and a log
     * line every time the user opens a preview.
     * </p>
     */
    private static final class Access {

        private static final Map<String, Access> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

        final boolean available;
        final String reason;
        final Class<?> telePad;
        private final Method updateConnectedState;
        private final Method inNetwork;
        private final Method isMaster;

        private Access(boolean available, String reason, Class<?> telePad, Method updateConnectedState,
            Method inNetwork, Method isMaster) {
            this.available = available;
            this.reason = reason;
            this.telePad = telePad;
            this.updateConnectedState = updateConnectedState;
            this.inNetwork = inNetwork;
            this.isMaster = isMaster;
        }

        static Access resolve(String className) {
            Access cached = CACHE.get(className);
            if (cached != null) return cached;
            Access resolved;
            try {
                Class<?> telePad = Class.forName(className);
                resolved = new Access(
                    true,
                    null,
                    telePad,
                    telePad.getMethod("updateConnectedState", boolean.class),
                    telePad.getMethod("inNetwork"),
                    telePad.getMethod("isMaster"));
                WikiShot.LOG.info("Ender IO TelePad compatibility available: class={}", className);
            } catch (ClassNotFoundException absent) {
                resolved = new Access(false, "Ender IO not installed (" + className + ")", null, null, null, null);
                WikiShot.LOG.debug("Ender IO TelePad compatibility inactive: {}", resolved.reason);
            } catch (RuntimeException | ReflectiveOperationException | LinkageError mismatch) {
                resolved = new Access(false, "incompatible Ender IO: " + mismatch, null, null, null, null);
                WikiShot.LOG.warn(
                    "Ender IO TelePad compatibility disabled: class={}, reason={}",
                    className,
                    String.valueOf(mismatch));
            }
            CACHE.put(className, resolved);
            return resolved;
        }

        void updateConnectedState(TileEntity tileEntity) {
            invoke(updateConnectedState, tileEntity, Boolean.TRUE);
        }

        boolean inNetwork(TileEntity tileEntity) {
            return Boolean.TRUE.equals(invoke(inNetwork, tileEntity));
        }

        boolean isMaster(TileEntity tileEntity) {
            return Boolean.TRUE.equals(invoke(isMaster, tileEntity));
        }

        private static Object invoke(Method method, Object target, Object... arguments) {
            try {
                return method.invoke(target, arguments);
            } catch (java.lang.reflect.InvocationTargetException thrown) {
                Throwable cause = thrown.getCause();
                if (cause instanceof RuntimeException) throw (RuntimeException) cause;
                if (cause instanceof Error) throw (Error) cause;
                throw new IllegalStateException(method.getName() + " threw", cause);
            } catch (IllegalAccessException denied) {
                throw new IllegalStateException(method.getName() + " is not accessible", denied);
            }
        }
    }

    /**
     * Keeps {@code formNetwork()}'s one global write out of the live game.
     *
     * <p>
     * {@code TravelController.instance.travelDestinations} is a live client-side {@code SetMultimap} the travel
     * staff reads. Reached entirely by reflection on the returned object, so no guava type and no Ender IO type
     * appears in WikiShot's own signature; a version that renames or retypes the field disables the guard and
     * says so in the report rather than throwing.
     * </p>
     */
    /**
     * Package-private, not private, so the regression can prove the spare still works while it is switched off.
     * Dead code that nobody exercises is not a spare; it is a trap for whoever turns it back on.
     */
    static final class TravelDestinationGuard {

        private final Object multimap;
        private final Set<Object> before;
        final String reason;
        int removed;

        private TravelDestinationGuard(Object multimap, Set<Object> before, String reason) {
            this.multimap = multimap;
            this.before = before;
            this.reason = reason;
        }

        /** A guard that watches nothing, so the caller needs no branch of its own. */
        static TravelDestinationGuard disabled() {
            return new TravelDestinationGuard(null, null, null);
        }

        static TravelDestinationGuard open(String controllerClassName) {
            try {
                Class<?> controller = Class.forName(controllerClassName);
                Field instanceField = controller.getField("instance");
                Object instance = instanceField.get(null);
                Field destinations = controller.getField("travelDestinations");
                Object multimap = destinations.get(instance);
                if (multimap == null) return new TravelDestinationGuard(null, null, "travelDestinations is null");
                return new TravelDestinationGuard(multimap, new HashSet<>(entries(multimap)), null);
            } catch (ClassNotFoundException absent) {
                return new TravelDestinationGuard(null, null, null);
            } catch (RuntimeException | ReflectiveOperationException | LinkageError failure) {
                return new TravelDestinationGuard(null, null, String.valueOf(failure));
            }
        }

        void close() {
            if (multimap == null) return;
            try {
                Method remove = multimapMethod(multimap, "remove", Object.class, Object.class);
                for (Object entry : new ArrayList<>(entries(multimap))) {
                    if (before.contains(entry)) continue;
                    Map.Entry<?, ?> pair = (Map.Entry<?, ?>) entry;
                    remove.invoke(multimap, pair.getKey(), pair.getValue());
                    removed++;
                }
            } catch (RuntimeException | ReflectiveOperationException | LinkageError failure) {
                WikiShot.LOG.warn(
                    "Ender IO travel destination guard could not restore the live multimap; a snapshot TelePad "
                        + "may have registered a travel destination",
                    failure);
            }
        }

        private static Collection<?> entries(Object multimap) throws ReflectiveOperationException {
            return (Collection<?>) multimapMethod(multimap, "entries").invoke(multimap);
        }

        /**
         * Resolves a {@code Multimap} method on the public interface rather than on the runtime class.
         *
         * <p>
         * This is not a style preference. Guava's concrete multimaps inherit {@code entries()} and
         * {@code remove(Object, Object)} from package-private classes such as {@code AbstractSetMultimap}, and a
         * {@code Method} whose declaring class is not accessible throws {@code IllegalAccessException} on
         * invoke — which is exactly what the first deployment of this guard did against the pack's Guava, while
         * the offline harness passed because the Guava on its classpath declares them somewhere public. The
         * interface is public in every Guava, so resolving there is version-independent. {@code setAccessible}
         * is the fallback for a multimap that is somehow not a {@code Multimap}.
         * </p>
         */
        static Method multimapMethod(Object multimap, String name, Class<?>... parameters)
            throws ReflectiveOperationException {
            try {
                return Class.forName("com.google.common.collect.Multimap")
                    .getMethod(name, parameters);
            } catch (ClassNotFoundException | NoSuchMethodException fallback) {
                Method method = multimap.getClass()
                    .getMethod(name, parameters);
                method.setAccessible(true);
                return method;
            }
        }
    }
}

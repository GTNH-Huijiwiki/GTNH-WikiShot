package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.effect.EntityWeatherEffect;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import dev.wikishot.WikiShot;
import dev.wikishot.selection.RegionSelection;

/**
 * The capture and restore policy for the entities inside a selection.
 *
 * <h2>Which entities</h2>
 *
 * <p>
 * The query box is the selection body in world space — {@code min} to {@code max + 1}, because a selection names
 * inclusive block cells and an entity lives in continuous coordinates. Anything intersecting it is a candidate.
 * </p>
 *
 * <p>
 * Three kinds are refused, and each for a reason that is about the data rather than about taste:
 * </p>
 *
 * <ul>
 * <li><b>Players.</b> A player is a viewer, not scenery, and reconstructing one needs a game profile, a skin
 * download and an inventory that belongs to somebody.</li>
 * <li><b>Weather effects.</b> {@code EntityWeatherEffect} is a lightning bolt: a few ticks of animation with no
 * persistent form at all.</li>
 * <li><b>Anything vanilla itself will not persist.</b> That test is not a list of class names — it is
 * {@code Entity.writeToNBTOptional}, which returns false when {@code EntityList} has no registry id for the
 * entity or when it is dead. An entity the game would not save to a region file is an entity WikiShot cannot
 * reliably rebuild either.</li>
 * </ul>
 *
 * <h2>Riding chains</h2>
 *
 * <p>
 * This is where a hand-written implementation would duplicate or lose things, and where vanilla's own contract
 * does the work instead. {@code writeToNBTOptional} refuses an entity that <em>is being ridden</em>
 * ({@code riddenByEntity != null}), while {@code writeToNBT} stores the entity's own vehicle under
 * {@code Riding} through {@code writeMountToNBT}, which has no such refusal. So a chain serialises exactly once,
 * rooted at the topmost rider, and every vehicle beneath it travels inside that one compound.
 * </p>
 *
 * <p>
 * Capture therefore walks {@code riddenByEntity} upward to the root of any chain it touches and records the root,
 * de-duplicated by entity id. A pig with a rider is captured once whether the query found the pig, the rider or
 * both; a boat inside the selection whose passenger is outside is still captured through that passenger, so the
 * relationship is never half-stored.
 * </p>
 *
 * <p>
 * Restore is the mirror, and it is vanilla's too: {@code AnvilChunkLoader.readChunkFromNBT} creates the root and
 * then walks {@code Riding} compounds, calling {@code mountEntity} on each link. {@link #restore} does the same
 * walk, so the rebuilt chain has the same shape the game would have loaded.
 * </p>
 *
 * <h2>Freezing</h2>
 *
 * <p>
 * A rebuilt entity has current values but no history, so every renderer that interpolates between a previous and
 * a current field would blend against a zero. Freezing copies current onto previous for position, rotation, head
 * yaw, body yaw, limb swing and swing progress through {@link EntityPoseFreeze}, the same routine the portrait
 * module relies on. Nothing is ticked, so a frozen entity draws the same on frame one and frame one thousand.
 * </p>
 */
final class RegionEntityCapture {

    /** Stage names, so a failure says which half of the lifecycle it came from. */
    static final String STAGE_CAPTURE = "capture-entity";
    static final String STAGE_RESTORE = "restore-entity";

    private RegionEntityCapture() {}

    /** The selection body in world space: inclusive cells become a continuous box from min to max + 1. */
    static AxisAlignedBB selectionBox(RegionSelection selection) {
        return AxisAlignedBB.getBoundingBox(
            selection.minimum.x,
            selection.minimum.y,
            selection.minimum.z,
            selection.maximum.x + 1.0D,
            selection.maximum.y + 1.0D,
            selection.maximum.z + 1.0D);
    }

    /**
     * Every candidate in the box, chains collapsed to their root, with no NBT written.
     *
     * <p>
     * Used by both preflight and capture so the number the user confirms is the number that will be stored.
     * Preflight stops here; capture goes on to serialise each root.
     * </p>
     */
    static List<Entity> collectRoots(World world, RegionSelection selection) {
        List<?> found = world.getEntitiesWithinAABBExcludingEntity(null, selectionBox(selection));
        List<Entity> roots = new ArrayList<>();
        Set<Integer> seen = new LinkedHashSet<>();
        if (found == null) return roots;
        for (Object candidate : found) {
            if (!(candidate instanceof Entity)) continue;
            Entity entity = (Entity) candidate;
            if (!eligible(entity)) continue;
            // Up to the top of any riding chain: that is the one entity vanilla will serialise, and every
            // vehicle below it rides along inside its compound.
            Entity root = entity;
            int guard = 0;
            while (root.riddenByEntity != null && guard++ < MAX_MOUNT_DEPTH) root = root.riddenByEntity;
            if (!eligible(root)) continue;
            if (seen.add(Integer.valueOf(root.getEntityId()))) roots.add(root);
        }
        return roots;
    }

    /** A riding chain longer than this is a cycle or a mod bug; either way the walk has to stop. */
    static final int MAX_MOUNT_DEPTH = 16;

    private static boolean eligible(Entity entity) {
        if (entity == null || entity.isDead) return false;
        // A viewer, not scenery, and not reconstructible without somebody's profile and inventory.
        if (entity instanceof EntityPlayer) return false;
        // Lightning: a handful of animation ticks with no persistent form.
        if (entity instanceof EntityWeatherEffect) return false;
        // The authority on "can this be saved at all" is the registry, asked the way the game asks it.
        return EntityList.getEntityString(entity) != null;
    }

    /**
     * Serialises one root, budget-checked before the compound exists.
     *
     * @return the snapshot, or {@code null} when vanilla refused to persist this entity
     */
    static RegionEntitySnapshot capture(Entity root, RegionSelection selection, int capturedSoFar) {
        // Asked before the allocation, not after: entity NBT is unbounded per entry, exactly like TileEntity NBT.
        RegionBudget.requireEntityBudget(capturedSoFar);
        NBTTagCompound nbt = new NBTTagCompound();
        if (!root.writeToNBTOptional(nbt)) return null;
        String id = EntityList.getEntityString(root);
        boolean inside = root.posX >= selection.minimum.x && root.posX < selection.maximum.x + 1.0D
            && root.posY >= selection.minimum.y
            && root.posY < selection.maximum.y + 1.0D
            && root.posZ >= selection.minimum.z
            && root.posZ < selection.maximum.z + 1.0D;
        return new RegionEntitySnapshot(
            id == null ? "" : id,
            root.getClass()
                .getName(),
            root.posX,
            root.posY,
            root.posZ,
            inside,
            nbt);
    }

    /**
     * Rebuilds one snapshot into the isolated world, chain and all.
     *
     * <p>
     * Returns every entity that has to be drawn, root first, exactly as {@code AnvilChunkLoader} would have added
     * them to a chunk. A chain whose vehicle fails to rebuild keeps the part that did: half a chain still draws
     * correctly, and losing the rider because a modded saddle-beast is gone would be worse.
     * </p>
     *
     * @return the rebuilt entities, empty when the root itself could not be created
     */
    static List<Entity> restore(RegionEntitySnapshot snapshot, World world) {
        List<Entity> rebuilt = new ArrayList<>();
        NBTTagCompound root = snapshot.copyNbt();
        Entity entity = EntityList.createEntityFromNBT(root, world);
        if (entity == null) return rebuilt;
        rebuilt.add(entity);
        // The same walk AnvilChunkLoader.readChunkFromNBT performs, bounded against a malformed compound.
        NBTTagCompound current = root;
        Entity rider = entity;
        int depth = 0;
        while (current.hasKey("Riding", 10) && depth++ < MAX_MOUNT_DEPTH) {
            NBTTagCompound mountNbt = current.getCompoundTag("Riding");
            Entity mount = EntityList.createEntityFromNBT(mountNbt, world);
            if (mount == null) break;
            rebuilt.add(mount);
            rider.mountEntity(mount);
            rider = mount;
            current = mountNbt;
        }
        for (Entity member : rebuilt) freeze(member);
        return rebuilt;
    }

    /**
     * Copies current state onto the previous-tick state a renderer would interpolate from.
     *
     * <p>
     * {@code mountEntity} repositions a rider onto its vehicle, so this runs after the whole chain is linked;
     * freezing first would preserve a position the mount is about to overwrite.
     * </p>
     */
    static void freeze(Entity entity) {
        // The shared routine: prev/last position, prev rotation, body and head yaw, limb swing and swing
        // progress. The portrait module freezes the same fields the same way.
        EntityPoseFreeze.freeze(entity);
    }

    /**
     * Rebuilds a whole scene's worth of entities, or none of them.
     *
     * <p>
     * The switch lives here rather than in the render session so that the entire entity lifecycle — which
     * entities are eligible, how a chain is stored, how it comes back, and what "off" means — is one class that
     * can be read and tested end to end. Off restores nothing at all: no entity object is constructed, so there
     * is nothing that could alter the blocks-and-TESRs picture the module produced before entities existed.
     * </p>
     *
     * <p>
     * A snapshot that cannot be rebuilt is counted and reported, never fatal. The blocks are the subject of a
     * region shot and the scenery is not, so losing a picture entirely because one modded creature's class is
     * gone from the pack would be the wrong trade — but it is never silent either.
     * </p>
     */
    static Restored restoreAll(List<RegionEntitySnapshot> snapshots, World world, boolean include, String subject) {
        List<Entity> rebuilt = new ArrayList<>();
        int failures = 0;
        if (include && snapshots != null) {
            for (RegionEntitySnapshot snapshot : snapshots) {
                try {
                    List<Entity> chain = restore(snapshot, world);
                    if (chain.isEmpty()) {
                        failures++;
                        logRestoreFailure(subject, snapshot, "the entity registry produced nothing", null);
                        continue;
                    }
                    rebuilt.addAll(chain);
                } catch (RuntimeException | LinkageError failure) {
                    failures++;
                    logRestoreFailure(subject, snapshot, "createEntityFromNBT threw", failure);
                }
            }
        }
        return new Restored(rebuilt, failures);
    }

    /** What {@link #restoreAll} produced: the entities to draw, and how many snapshots did not come back. */
    static final class Restored {

        final List<Entity> entities;
        final int failures;

        private Restored(List<Entity> entities, int failures) {
            this.entities = java.util.Collections.unmodifiableList(entities);
            this.failures = failures;
        }
    }

    static void logRestoreFailure(String subject, RegionEntitySnapshot snapshot, String reason, Throwable failure) {
        WikiShot.LOG.warn(
            "Region entity restore skipped: subject={}, stage={}, registryId={}, capturedClass={}, "
                + "pos=({},{},{}), reason={}",
            subject,
            STAGE_RESTORE,
            snapshot.entityId,
            snapshot.capturedClass,
            decimal(snapshot.x),
            decimal(snapshot.y),
            decimal(snapshot.z),
            reason,
            failure);
    }

    /** One line per rejected entity, so a missing mob is never silent. */
    static void logCaptureFailure(String subject, Entity entity, String reason, Throwable failure) {
        WikiShot.LOG.warn(
            "Region entity skipped: subject={}, stage={}, entityClass={}, registryId={}, pos=({},{},{}), reason={}",
            subject,
            STAGE_CAPTURE,
            entity == null ? "<null>"
                : entity.getClass()
                    .getName(),
            entity == null ? "<null>" : String.valueOf(EntityList.getEntityString(entity)),
            entity == null ? "?" : decimal(entity.posX),
            entity == null ? "?" : decimal(entity.posY),
            entity == null ? "?" : decimal(entity.posZ),
            reason,
            failure);
    }

    private static String decimal(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}

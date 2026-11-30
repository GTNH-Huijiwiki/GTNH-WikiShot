package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.item.ItemStack;

import dev.wikishot.WikiShot;

/**
 * Discovers every previewable multiblock controller from GregTech's own registry, metadata only.
 *
 * <p>
 * The source is {@code GregTechAPI.METATILEENTITIES}, the array GregTech itself indexes machines by, filtered to
 * entries that implement StructureLib's {@code IConstructable}. That is the whole discovery rule: a controller is
 * previewable exactly when it can describe how to build itself. Nothing is hardcoded, no machine is named, and a
 * mod that adds a constructable multiblock after this file was written appears without any change here.
 * </p>
 *
 * <p>
 * Nothing in this class constructs a machine, builds a structure or touches a world. The heaviest thing it does
 * is ask each candidate for its item form and its localized name — the same calls the item tooltip makes. A
 * candidate that throws is dropped with a log line and the scan continues, because one broken third-party machine
 * must not empty the catalog.
 * </p>
 *
 * <p>
 * Deduplication happens on three levels, in order, because GregTech's registry legitimately contains all three
 * kinds of repeat:
 * </p>
 *
 * <ol>
 * <li><b>Empty slots.</b> The array is sparse; most of its 65536 entries are null.</li>
 * <li><b>Alias slots.</b> The same MetaTileEntity object registered at more than one index, which would otherwise
 * appear as several identical subjects. Detected by object identity, lowest index wins.</li>
 * <li><b>Duplicate names.</b> Distinct objects sharing GregTech's internal machine name, which is what the
 * subject id is built from. Lowest index wins, and the loser is logged with both indices so a genuine registry
 * clash is visible rather than silently resolved.</li>
 * </ol>
 */
final class GtMultiblockCatalog {

    private GtMultiblockCatalog() {}

    static final class Scan {

        final List<GtMultiblockEntry> entries;
        final int registrySize;
        final int occupiedSlots;
        final int constructableSlots;
        final int aliasSlots;
        final int duplicateNames;
        final int failures;
        final long scanNanos;

        private Scan(List<GtMultiblockEntry> entries, int registrySize, int occupiedSlots, int constructableSlots,
            int aliasSlots, int duplicateNames, int failures, long scanNanos) {
            this.entries = java.util.Collections.unmodifiableList(entries);
            this.registrySize = registrySize;
            this.occupiedSlots = occupiedSlots;
            this.constructableSlots = constructableSlots;
            this.aliasSlots = aliasSlots;
            this.duplicateNames = duplicateNames;
            this.failures = failures;
            this.scanNanos = scanNanos;
        }

        String summary() {
            return String.format(
                Locale.ROOT,
                "registry=%d, occupied=%d, constructable=%d, listed=%d, aliasSlots=%d, duplicateNames=%d, "
                    + "failures=%d, scanMs=%.1f",
                Integer.valueOf(registrySize),
                Integer.valueOf(occupiedSlots),
                Integer.valueOf(constructableSlots),
                Integer.valueOf(entries.size()),
                Integer.valueOf(aliasSlots),
                Integer.valueOf(duplicateNames),
                Integer.valueOf(failures),
                Double.valueOf(scanNanos / 1_000_000.0D));
        }
    }

    static Scan scan() {
        long started = System.nanoTime();
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) {
            return new Scan(new ArrayList<GtMultiblockEntry>(), 0, 0, 0, 0, 0, 0, System.nanoTime() - started);
        }
        Map<Object, Integer> identitySeen = new IdentityHashMap<>();
        Map<String, GtMultiblockEntry> bySubjectId = new LinkedHashMap<>();
        int registrySize = access.registrySize();
        int occupied = 0;
        int constructable = 0;
        int aliasSlots = 0;
        int duplicateNames = 0;
        int failures = 0;
        for (int index = 0; index < registrySize; index++) {
            Object candidate;
            try {
                candidate = access.registryEntry(index);
            } catch (RuntimeException | LinkageError failure) {
                failures++;
                continue;
            }
            if (candidate == null) continue;
            occupied++;
            if (!access.isConstructable(candidate)) continue;
            constructable++;
            if (identitySeen.containsKey(candidate)) {
                aliasSlots++;
                continue;
            }
            identitySeen.put(candidate, Integer.valueOf(index));
            try {
                GtMultiblockEntry entry = describe(access, candidate, index);
                if (entry == null) {
                    failures++;
                    continue;
                }
                GtMultiblockEntry previous = bySubjectId.get(entry.subjectId);
                if (previous != null) {
                    duplicateNames++;
                    boolean replace = isLegacy(previous.implementationClass) && !isLegacy(entry.implementationClass);
                    GtMultiblockEntry kept = replace ? entry : previous;
                    GtMultiblockEntry dropped = replace ? previous : entry;
                    WikiShot.LOG.info(
                        "Duplicate multiblock subject id: module={}, subject={}, kept={} ({}), dropped={} ({})",
                        GtMultiblockModule.ID,
                        entry.subjectId,
                        Integer.valueOf(kept.registryIndex),
                        kept.implementationClass,
                        Integer.valueOf(dropped.registryIndex),
                        dropped.implementationClass);
                    if (!replace) continue;
                }
                bySubjectId.put(entry.subjectId, entry);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                failures++;
                WikiShot.LOG.warn(
                    "Skipping a multiblock controller that could not describe itself: module={}, slot={}, class={}",
                    GtMultiblockModule.ID,
                    Integer.valueOf(index),
                    candidate.getClass()
                        .getName(),
                    GtMultiblockAccess.unwrap(failure));
            }
        }
        Scan scan = new Scan(
            new ArrayList<>(bySubjectId.values()),
            registrySize,
            occupied,
            constructable,
            aliasSlots,
            duplicateNames,
            failures,
            System.nanoTime() - started);
        WikiShot.LOG.info("GT multiblock registry scanned: module={}, {}", GtMultiblockModule.ID, scan.summary());
        return scan;
    }

    /**
     * When GregTech reworks a machine's structure it keeps the old controller registered, so that machines already
     * built in a world keep working, and registers the new one under the same internal name. The old one is the one
     * to leave out: its structure is not what the machine is built as any more. It may sit in the lower or the higher
     * registry slot, and its class name is what says which it is.
     */
    private static boolean isLegacy(String implementationClass) {
        return implementationClass.endsWith("Legacy");
    }

    private static GtMultiblockEntry describe(GtMultiblockAccess.Resolved access, Object candidate, int index)
        throws ReflectiveOperationException {
        String metaName = access.metaName(candidate);
        String subjectId = subjectId(metaName, index);
        String localizedName = safeLocalName(access, candidate);
        String itemName = safeItemName(access, candidate);
        String implementationClass = candidate.getClass()
            .getName();
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                subjectId,
                metaName,
                localizedName,
                itemName,
                candidate.getClass()
                    .getSimpleName(),
                "meta " + index,
                "multiblock"));
        return new GtMultiblockEntry(
            subjectId,
            index,
            metaName,
            localizedName.isEmpty() ? itemName : localizedName,
            implementationClass,
            access.isSurvivalConstructable(candidate),
            access.isPreviewModifier(candidate),
            aliases);
    }

    /**
     * A stable id built from GregTech's own internal machine name.
     *
     * <p>
     * That name is what GregTech itself uses to identify a machine in NBT, so it survives a registry index
     * shifting between pack versions, which a raw meta id would not. The index is only the fallback for a machine
     * that declares no name at all.
     * </p>
     */
    private static String subjectId(String metaName, int index) {
        String normalized = metaName == null ? ""
            : metaName.trim()
                .toLowerCase(Locale.ROOT)
                .replace(' ', '_');
        StringBuilder builder = new StringBuilder(normalized.length());
        for (int position = 0; position < normalized.length(); position++) {
            char character = normalized.charAt(position);
            boolean allowed = character >= 'a' && character <= 'z' || character >= '0' && character <= '9'
                || character == '_'
                || character == '.'
                || character == '-';
            if (allowed) builder.append(character);
        }
        String cleaned = builder.toString();
        return cleaned.isEmpty() ? "meta_" + index : cleaned;
    }

    private static String safeLocalName(GtMultiblockAccess.Resolved access, Object candidate) {
        try {
            return access.localName(candidate);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return "";
        }
    }

    /**
     * The item form's display name, which is what a player recognises.
     *
     * <p>
     * Wrapped because {@code getStackForm} runs machine code and {@code getDisplayName} runs localization: both
     * are third-party and both are allowed to fail without costing the catalog an entry.
     * </p>
     */
    private static String safeItemName(GtMultiblockAccess.Resolved access, Object candidate) {
        try {
            ItemStack stack = access.stackForm(candidate, 1L);
            if (stack == null || stack.getItem() == null) return "";
            String name = stack.getDisplayName();
            return name == null ? "" : name;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return "";
        }
    }
}

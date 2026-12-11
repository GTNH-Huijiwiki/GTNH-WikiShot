package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Metadata for one discovered multiblock controller. Holds no machine and builds nothing.
 *
 * <p>
 * The registry index is kept alongside the identity so a build can go back to the exact slot it was discovered
 * in, and so a slot that has been replaced since the catalog was taken is detected rather than silently built as
 * a different machine.
 * </p>
 */
final class GtMultiblockEntry {

    final String subjectId;
    final int registryIndex;
    final String metaName;
    final String localizedName;
    final String implementationClass;
    final boolean survivalCapable;
    final boolean previewModifier;
    final List<String> searchAliases;

    GtMultiblockEntry(String subjectId, int registryIndex, String metaName, String localizedName,
        String implementationClass, boolean survivalCapable, boolean previewModifier, List<String> searchAliases) {
        this.subjectId = subjectId;
        this.registryIndex = registryIndex;
        this.metaName = metaName;
        this.localizedName = localizedName;
        this.implementationClass = implementationClass;
        this.survivalCapable = survivalCapable;
        this.previewModifier = previewModifier;
        List<String> aliases = new ArrayList<>();
        if (searchAliases != null) {
            for (String alias : searchAliases) {
                if (alias != null && !alias.trim()
                    .isEmpty()) {
                    aliases.add(alias.trim());
                }
            }
        }
        this.searchAliases = Collections.unmodifiableList(aliases);
    }

    /**
     * The live registry object this entry was built from, or {@code null} when the slot no longer matches.
     *
     * <p>
     * GregTech's registry is a plain array other mods write into during load, so a catalog taken earlier is a
     * snapshot of names, not a handle. Re-reading the slot and checking the class keeps a stale subject from
     * quietly building whatever now occupies its index.
     * </p>
     */
    Object prototype(GtMultiblockAccess.Resolved access) {
        if (access == null || registryIndex < 0 || registryIndex >= access.registrySize()) return null;
        Object candidate = access.registryEntry(registryIndex);
        if (candidate == null) return null;
        return candidate.getClass()
            .getName()
            .equals(implementationClass) ? candidate : null;
    }

    /** The same controller under another subject id, used when two controllers share a machine name. */
    GtMultiblockEntry withSubjectId(String newSubjectId) {
        return new GtMultiblockEntry(
            newSubjectId,
            registryIndex,
            metaName,
            localizedName,
            implementationClass,
            survivalCapable,
            previewModifier,
            searchAliases);
    }

    String displayName() {
        return localizedName.isEmpty() ? metaName : localizedName;
    }
}

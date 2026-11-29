package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.util.Map;

import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/**
 * Syncs SGCraft {@code SGBaseTE} interpolation fields ({@code lastIrisPhase}, {@code lastRingAngle}) after NBT load so
 * non-ticking snapshots draw closed irises and static ring orientations accurately at {@code partialTicks == 0.0F}.
 */
final class SgCraftSnapshotPreparation implements SnapshotStatePreparation {

    private static final String SG_BASE_TE_CLASS = "gcewing.sg.tileentities.SGBaseTE";

    private static volatile boolean resolved;
    private static volatile Class<?> sgBaseTeClass;
    private static volatile Field irisPhaseField;
    private static volatile Field lastIrisPhaseField;
    private static volatile Field ringAngleField;
    private static volatile Field lastRingAngleField;

    @Override
    public String id() {
        return "sgcraft-snapshot-state";
    }

    @Override
    public Report prepare(Context context) {
        if (!ensureResolved()) {
            return Report.skipped(id(), "SGCraft SGBaseTE not present");
        }
        int candidates = 0;
        int synced = 0;
        int failures = 0;
        for (Map.Entry<BlockPosition, TileEntity> entry : context.tileEntities.entrySet()) {
            TileEntity tile = entry.getValue();
            if (tile == null || !sgBaseTeClass.isInstance(tile)) continue;
            candidates++;
            try {
                lastIrisPhaseField.setInt(tile, irisPhaseField.getInt(tile));
                lastRingAngleField.setDouble(tile, ringAngleField.getDouble(tile));
                synced++;
            } catch (IllegalAccessException | RuntimeException failure) {
                failures++;
            }
        }
        return new Report(
            id(),
            candidates,
            synced,
            synced,
            synced,
            failures,
            synced > 0 ? "syncedIrisAndRingPhase=" + synced : "");
    }

    private static boolean ensureResolved() {
        if (resolved) return sgBaseTeClass != null;
        synchronized (SgCraftSnapshotPreparation.class) {
            if (!resolved) {
                try {
                    Class<?> type = Class
                        .forName(SG_BASE_TE_CLASS, false, SgCraftSnapshotPreparation.class.getClassLoader());
                    Field irisPhase = type.getField("irisPhase");
                    Field lastIrisPhase = type.getField("lastIrisPhase");
                    Field ringAngle = type.getField("ringAngle");
                    Field lastRingAngle = type.getField("lastRingAngle");
                    irisPhase.setAccessible(true);
                    lastIrisPhase.setAccessible(true);
                    ringAngle.setAccessible(true);
                    lastRingAngle.setAccessible(true);
                    sgBaseTeClass = type;
                    irisPhaseField = irisPhase;
                    lastIrisPhaseField = lastIrisPhase;
                    ringAngleField = ringAngle;
                    lastRingAngleField = lastRingAngle;
                } catch (ClassNotFoundException | NoSuchFieldException | RuntimeException | LinkageError ignored) {
                    sgBaseTeClass = null;
                    irisPhaseField = null;
                    lastIrisPhaseField = null;
                    ringAngleField = null;
                    lastRingAngleField = null;
                } finally {
                    resolved = true;
                }
            }
            return sgBaseTeClass != null;
        }
    }
}

package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/**
 * Restores client-only Thaumcraft multiblock render fields that are normally advanced on ticks or neighbor updates
 * rather than saved in NBT.
 *
 * <p>
 * Covers two Thaumcraft renderer fields:
 * </p>
 *
 * <ul>
 * <li>{@code TileInfusionMatrix.startUp}: starts at {@code 0.0F} after NBT load and only ramps to {@code 1.0F} inside
 * {@code updateEntity()} while {@code active == true}. {@code TileRunicMatrixRenderer} multiplies the matrix's tilted
 * orientation and expansion by {@code startUp}.</li>
 * <li>{@code TileAlembic.aboveFurnace} / {@code aboveAlembic}: recomputed on neighbor change by
 * {@code getAppearance()}, not stored in NBT. Also recognizes Thaumic Bases' {@code TileAdvAlchemicalFurnace}
 * (subclass of {@code TileAlchemyFurnace}) directly underneath so alembics connect cleanly.</li>
 * </ul>
 */
final class ThaumcraftSnapshotPreparation implements SnapshotStatePreparation {

    private static final String MATRIX_CLASS = "thaumcraft.common.tiles.TileInfusionMatrix";
    private static final String ALEMBIC_CLASS = "thaumcraft.common.tiles.TileAlembic";
    private static final String ALCHEMY_FURNACE_CLASS = "thaumcraft.common.tiles.TileAlchemyFurnace";

    private static volatile boolean resolved;
    private static volatile Class<?> matrixClass;
    private static volatile Field activeField;
    private static volatile Field startUpField;
    private static volatile Class<?> alembicClass;
    private static volatile Method getAppearanceMethod;
    private static volatile Field aboveFurnaceField;
    private static volatile Class<?> alchemyFurnaceClass;

    @Override
    public String id() {
        return "thaumcraft-snapshot-state";
    }

    @Override
    public Report prepare(Context context) {
        if (!ensureResolved()) {
            return Report.skipped(id(), "Thaumcraft TileEntities not present");
        }
        int candidates = 0;
        int prepared = 0;
        int failures = 0;
        int matrices = 0;
        int alembics = 0;
        for (Map.Entry<BlockPosition, TileEntity> entry : context.tileEntities.entrySet()) {
            TileEntity tile = entry.getValue();
            if (tile == null) continue;
            if (matrixClass != null && matrixClass.isInstance(tile)) {
                candidates++;
                try {
                    if (activeField.getBoolean(tile)) {
                        startUpField.setFloat(tile, 1.0F);
                        prepared++;
                        matrices++;
                    }
                } catch (IllegalAccessException | RuntimeException failure) {
                    failures++;
                }
            } else if (alembicClass != null && alembicClass.isInstance(tile)) {
                candidates++;
                try {
                    getAppearanceMethod.invoke(tile);
                    if (aboveFurnaceField != null && alchemyFurnaceClass != null
                        && !aboveFurnaceField.getBoolean(tile)) {
                        TileEntity below = context.tileEntities
                            .get(new BlockPosition(tile.xCoord, tile.yCoord - 1, tile.zCoord));
                        if (below != null && alchemyFurnaceClass.isInstance(below)) {
                            aboveFurnaceField.setBoolean(tile, true);
                        }
                    }
                    prepared++;
                    alembics++;
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    failures++;
                }
            }
        }
        StringBuilder detail = new StringBuilder();
        if (matrices > 0) detail.append("infusionMatrixStartUp=1.0(")
            .append(matrices)
            .append(')');
        if (alembics > 0) {
            if (detail.length() > 0) detail.append(", ");
            detail.append("alembicAppearance=")
                .append(alembics);
        }
        return new Report(id(), candidates, prepared, prepared, prepared, failures, detail.toString());
    }

    private static boolean ensureResolved() {
        if (resolved) return matrixClass != null || alembicClass != null;
        synchronized (ThaumcraftSnapshotPreparation.class) {
            if (!resolved) {
                ClassLoader loader = ThaumcraftSnapshotPreparation.class.getClassLoader();
                try {
                    Class<?> type = Class.forName(MATRIX_CLASS, false, loader);
                    Field active = type.getField("active");
                    Field startUp = type.getField("startUp");
                    active.setAccessible(true);
                    startUp.setAccessible(true);
                    matrixClass = type;
                    activeField = active;
                    startUpField = startUp;
                } catch (ClassNotFoundException | NoSuchFieldException | RuntimeException | LinkageError ignored) {
                    matrixClass = null;
                    activeField = null;
                    startUpField = null;
                }
                try {
                    Class<?> alembic = Class.forName(ALEMBIC_CLASS, false, loader);
                    Method appearance = alembic.getMethod("getAppearance");
                    Field aboveFurnace = alembic.getField("aboveFurnace");
                    aboveFurnace.setAccessible(true);
                    alembicClass = alembic;
                    getAppearanceMethod = appearance;
                    aboveFurnaceField = aboveFurnace;
                    try {
                        alchemyFurnaceClass = Class.forName(ALCHEMY_FURNACE_CLASS, false, loader);
                    } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {
                        alchemyFurnaceClass = null;
                    }
                } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException | RuntimeException
                    | LinkageError ignored) {
                    alembicClass = null;
                    getAppearanceMethod = null;
                    aboveFurnaceField = null;
                    alchemyFurnaceClass = null;
                } finally {
                    resolved = true;
                }
            }
            return matrixClass != null || alembicClass != null;
        }
    }
}

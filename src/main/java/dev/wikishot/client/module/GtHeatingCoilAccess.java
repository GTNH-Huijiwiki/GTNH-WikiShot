package dev.wikishot.client.module;

import net.minecraft.block.Block;

/**
 * The one GregTech type the running state needs: {@code gregtech.api.interfaces.IHeatingCoil}.
 *
 * <p>
 * That interface is the coil contract itself, not a convenience. It is what {@code GTStructureUtility.ofCoil}
 * tests a structure block against ({@code block instanceof IHeatingCoil}, then
 * {@code getCoilHeat(world.getBlockMetadata(x, y, z))}), and in this pack exactly one block implements it:
 * {@code gregtech.common.blocks.BlockCasings5}. So recognising coils by this interface is the same test the
 * machine's own structure check performs, which is why the feature needs no machine ids, no coordinates and no
 * list of controllers.
 * </p>
 *
 * <p>
 * It is reached by name and resolved once, like every other optional GregTech handle in this module, so a pack
 * without GregTech — or with a version that moves the interface — loses the running-state parameter and keeps
 * ordinary stopped-machine previews instead of failing.
 * </p>
 */
final class GtHeatingCoilAccess {

    private static final String I_HEATING_COIL = "gregtech.api.interfaces.IHeatingCoil";

    private static volatile GtHeatingCoilAccess resolved;
    private static volatile boolean attempted;
    private static volatile String failure = "";

    private final Class<?> coilType;

    private GtHeatingCoilAccess(Class<?> coilType) {
        this.coilType = coilType;
    }

    /** The resolved contract, or {@code null} when this client cannot recognise coils. Cheap after the first call. */
    static GtHeatingCoilAccess resolved() {
        GtHeatingCoilAccess current = resolved;
        if (attempted) return current;
        synchronized (GtHeatingCoilAccess.class) {
            if (!attempted) {
                current = create();
                resolved = current;
                attempted = true;
            }
            return resolved;
        }
    }

    /** Why coils cannot be recognised here, or {@code ""} when they can. Never throws. */
    static String unavailableReason() {
        resolved();
        return failure;
    }

    private static GtHeatingCoilAccess create() {
        try {
            Class<?> type = Class.forName(I_HEATING_COIL, false, GtHeatingCoilAccess.class.getClassLoader());
            if (!type.isInterface()) {
                failure = I_HEATING_COIL + " is not an interface";
                return null;
            }
            return new GtHeatingCoilAccess(type);
        } catch (ClassNotFoundException missing) {
            failure = "GregTech heating coil contract unavailable (" + I_HEATING_COIL + ")";
            return null;
        } catch (RuntimeException | LinkageError failure) {
            GtHeatingCoilAccess.failure = failure.getClass()
                .getSimpleName() + ": "
                + failure.getMessage();
            return null;
        }
    }

    /** Whether this block is a heating coil, by the machine's own test. */
    boolean isHeatingCoil(Block block) {
        return block != null && coilType.isInstance(block);
    }

    @Override
    public String toString() {
        return "GtHeatingCoilAccess[" + coilType.getName() + "]";
    }
}

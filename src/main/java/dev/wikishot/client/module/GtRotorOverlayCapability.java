package dev.wikishot.client.module;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Which native GregTech entry point reaches a machine's rotor overlay, which block class draws it, and which states
 * it can be frozen in.
 *
 * <p>
 * A capability is defined by <em>the calls the machine needs</em>, never by how the machine looks. That distinction
 * is not cosmetic: GregTech's {@code onValueUpdate(byte)} is a per-class custom protocol
 * ({@code IMetaTileEntity} documents the byte as "a small bit of Data ... only for Information, which is visible as
 * Texture to the outside", and tells machines that only want an active/redstone state to use {@code setActive}
 * instead), so the large turbine's turbine-present bit means nothing to any other class. Sending one family's byte
 * to the other would be reading a foreign protocol even on the days it happens to be harmless.
 * </p>
 *
 * <h2>Why membership is decided by base class</h2>
 *
 * <p>
 * The controller class comes from the machine registry, so it can be tested with {@code isAssignableFrom} against
 * each capability's base type and cached. Name matching or "the structure looks like a 3x3 shell" would both be
 * wrong, and the counterexample is in this pack: {@code MTEXLTurbineBase} is named like a turbine, extends
 * {@code MTEExtendedPowerMultiBlockBase} rather than the large-turbine base, and has no overlay call anywhere — so
 * nothing about it belongs to this nine-cell system. It would still fail <em>silently</em> if it were swept in,
 * because {@code onTextureUpdate()} is a {@code default} no-op on {@code IMetaTileEntity}: a machine that cannot
 * draw the overlay accepts the call and draws nothing.
 * </p>
 *
 * <h2>The machine that offers the parameter need not be the block that draws</h2>
 *
 * <p>
 * Two of the three families draw from the controller, so the block the user previews is the block that registers
 * the nine cells — which is why the two roles were conflated here until the third family arrived. The rotor
 * <em>hatch</em> is not like that. Machines such as {@code MTESpinmatron} and the GT++ XL turbines carry no rotor
 * drawing of their own: they take a rotor hatch in the structure, and the <em>hatch</em> registers nine cells
 * around its own position and facing. So a capability names a set of controller classes, which decides whether the
 * row is offered at all, and separately the single block class whose overlay is then driven. For the first two
 * families those are the same name.
 * </p>
 *
 * <p>
 * That split is also the reason the hatch is the right unit of work rather than "every machine with blades". The
 * hatch is one class with one documented state machine — {@code isActive()} first, {@code hasTurbine()} second,
 * both read by its own {@code setTurbineOverlay()} — and supporting it covers every machine that uses one without
 * asking any controller anything. The alternative, sweeping controllers for an animation, would have to guess per
 * machine which field is the rotor flag, and would guess wrong silently.
 * </p>
 *
 * <h2>What is deliberately not here</h2>
 *
 * <p>
 * A handful of further GregTech and GT++ classes do register these same nine cells and are not covered:
 * {@code MTELargeTurbineLegacy} and the goodgenerator {@code MTELargeTurbineBaseLegacy} (the older large turbines,
 * which extend a different base from the modern ones), {@code MTEAirFilterBase} (whose rotor is a fan),
 * {@code MTELargerTurbineBaseLegacy}, and the GT++ {@code MTEIndustrialCentrifugeLegacy}. Each is a real machine
 * with its own entry point and its own state mapping, so each needs its own verified row here rather than a guess.
 * They are listed so the next person knows the boundary is drawn on purpose and where the next line goes.
 * </p>
 */
enum GtRotorOverlayCapability {

    /**
     * The GregTech large turbines, whose controller registers all nine cells itself.
     *
     * <p>
     * The only family that needs both channels and all three states. {@code setTurbineOverlay()} picks the icons
     * from {@code isActive()} first and {@code hasTurbine()} second, and the turbine flag is a client-only field
     * that no NBT and no public setter ever writes — the generic custom-data byte is the only way in, which is why
     * this capability needs {@code onValueUpdate} as well as {@code setActive}.
     * </p>
     */
    LARGE_TURBINE_THREE_STATE(
        new String[] { "gregtech.common.tileentities.machines.multi.turbines.MTELargeTurbineBase" },
        "gregtech.common.tileentities.machines.multi.turbines.MTELargeTurbineBase", "",
        new GtRotorState[] { GtRotorState.NONE, GtRotorState.IDLE, GtRotorState.SPINNING }, true),

    /**
     * The GregTech industrial centrifuge, whose overlay entry reads {@code isActive()} and nothing else.
     *
     * <p>
     * Two states, not three: the machine always has blades, so there is no empty-shell icon set to choose. It also
     * needs no custom-data byte at all, which is exactly the difference this table exists to record.
     * </p>
     */
    INDUSTRIAL_CENTRIFUGE_TWO_STATE(
        new String[] { "gregtech.common.tileentities.machines.multi.MTEIndustrialCentrifuge" },
        "gregtech.common.tileentities.machines.multi.MTEIndustrialCentrifuge", "",
        new GtRotorState[] { GtRotorState.IDLE, GtRotorState.SPINNING }, false),

    /**
     * The rotor hatch — {@code gregtech:gt.blockmachines} at meta 30010 — which draws for the machines that take one.
     *
     * <p>
     * Three states again, and from the same three icon sets as the large turbine: the hatch's own
     * {@code setTurbineOverlay()} chooses {@code TURBINE_NEW_ACTIVE}, {@code TURBINE_NEW} or
     * {@code TURBINE_NEW_EMPTY} from {@code isActive()} and {@code hasTurbine()}. It needs no custom-data byte —
     * {@code onTextureUpdate()} is its entry point — but it does need one extra write that the other two do not:
     * {@code hasTurbine()} asks the inventory on the server and a plain boolean field on the client, and that field
     * is what a snapshot is. Nothing else carries it: it is not in NBT (the hatch saves only two unrelated booleans)
     * and its only other writer is a GT++ network packet. So this is the one family that has to name a field, and
     * {@code mHasTurbine} is that field.
     * </p>
     *
     * <p>
     * The controllers are listed rather than discovered. Both were checked against the pack: {@code MTESpinmatron}
     * declares a hatch element typed {@code MTEHatchTurbine} (its {@code ROTOR_ASSEMBLY}), and
     * {@code MTELargerTurbineBaseLegacy} holds an {@code ArrayList<MTEHatchTurbine>} it drives directly. The second
     * is abstract, which is deliberate: {@code isAssignableFrom} then covers all of the GT++ XL turbine variants.
     * </p>
     */
    ROTOR_HATCH_THREE_STATE(new String[] { "gregtech.common.tileentities.machines.multi.MTESpinmatron",
        "gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.turbines.MTELargerTurbineBaseLegacy" },
        "gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchTurbine", "mHasTurbine",
        new GtRotorState[] { GtRotorState.NONE, GtRotorState.IDLE, GtRotorState.SPINNING }, false);

    /** The controller classes that make this capability offerable, by name. Any one of them is enough. */
    private final String[] controllerClassNames;
    /** The one block class that actually registers the nine cells, by name. */
    private final String targetClassName;
    /** The private boolean that carries "a rotor is fitted" on the client, or {@code ""} when the family has none. */
    private final String presenceFieldName;
    private final List<GtRotorState> states;
    private final boolean needsCustomDataByte;
    private volatile Class<?>[] controllerTypes;
    private volatile boolean controllersResolved;
    private volatile Class<?> targetType;
    private volatile boolean targetResolved;
    private volatile String resolutionFailure = "";

    GtRotorOverlayCapability(String[] controllerClassNames, String targetClassName, String presenceFieldName,
        GtRotorState[] states, boolean needsCustomDataByte) {
        this.controllerClassNames = controllerClassNames.clone();
        this.targetClassName = targetClassName;
        this.presenceFieldName = presenceFieldName;
        this.states = Collections.unmodifiableList(Arrays.asList(states.clone()));
        this.needsCustomDataByte = needsCustomDataByte;
    }

    /**
     * Whether reaching this family's state needs the generic custom-data byte as well as {@code setActive}.
     *
     * <p>
     * True only for the large turbines, and it is a property of their protocol rather than of their icon count: the
     * "a rotor is fitted" flag they draw from is written by that byte and by nothing else — it is not in NBT and it
     * has no public setter. The centrifuge picks its icons from the active state alone, and the rotor hatch carries
     * its flag in an ordinary field instead.
     * </p>
     */
    boolean needsCustomDataByte() {
        return needsCustomDataByte;
    }

    /**
     * The private boolean this family's drawing block reads for "a rotor is fitted", or {@code ""} when the family
     * reports that through a channel instead.
     */
    String presenceFieldName() {
        return presenceFieldName;
    }

    /** Whether {@link #presenceFieldName()} names a field that has to be written. */
    boolean needsPresenceField() {
        return !presenceFieldName.isEmpty();
    }

    /** The block class that draws the nine cells, by name. Not always a controller — see the class note. */
    String targetClassName() {
        return targetClassName;
    }

    /**
     * The controller classes that offer this capability, by name.
     *
     * <p>
     * Exposed so the offline checks can prove the families claim disjoint sets: {@link #of} returns the first family
     * that claims a class, so a class listed by two families would silently take the earlier one's states.
     * </p>
     */
    String[] controllerClassNames() {
        return controllerClassNames.clone();
    }

    /** Every state this capability offers, in the order a panel should list them. */
    List<GtRotorState> states() {
        return states;
    }

    /** The state a machine is built in when the user has not asked for anything else. */
    GtRotorState defaultState() {
        return GtRotorState.DEFAULT;
    }

    boolean supports(GtRotorState state) {
        return state != null && states.contains(state);
    }

    /**
     * Whether one meta tile entity is the block that draws this capability's overlay.
     *
     * <p>
     * Deliberately tests the <em>target</em> and not the controller: for the rotor hatch family the controller is a
     * different class entirely, and asking the wrong one would find the machine and then drive nothing.
     * </p>
     */
    boolean holds(Object metaTileEntity) {
        if (metaTileEntity == null) return false;
        Class<?> target = resolveTarget();
        return target != null && target.isInstance(metaTileEntity);
    }

    /** The offered states as the integers the parameter machinery carries. */
    int[] stateValues() {
        int[] values = new int[states.size()];
        for (int index = 0; index < values.length; index++) {
            values[index] = states.get(index).value;
        }
        return values;
    }

    /** Why this capability cannot be recognised on this client, or {@code ""} when it can. Never throws. */
    String unavailableReason() {
        resolveTarget();
        return resolutionFailure;
    }

    /**
     * The capability a controller class belongs to, or {@code null} when it is in no family.
     *
     * <p>
     * {@code null} is a real answer and the common one: most multiblocks have no rotor overlay at all, and a machine
     * that gets no capability is handed over completely untouched. Matching is against each family's controller
     * list, one family at a time, so a controller listed by two families would silently belong to the first —
     * {@link GtRotorOverlayChecks} exists to make that impossible to introduce unnoticed.
     * </p>
     */
    static GtRotorOverlayCapability of(Class<?> controllerClass) {
        if (controllerClass == null) return null;
        for (GtRotorOverlayCapability capability : values()) {
            for (Class<?> controller : capability.resolveControllers()) {
                if (controller != null && controller.isAssignableFrom(controllerClass)) return capability;
            }
        }
        return null;
    }

    /**
     * Resolves the controller types once, and once only.
     *
     * <p>
     * A name that will not load keeps its slot as {@code null} rather than failing the family: the other controller
     * of a family is still worth having, and a client missing one GT++ class should not lose the parameter for the
     * machines that are present.
     * </p>
     */
    private Class<?>[] resolveControllers() {
        if (controllersResolved) return controllerTypes;
        synchronized (this) {
            if (!controllersResolved) {
                Class<?>[] loaded = new Class<?>[controllerClassNames.length];
                for (int index = 0; index < controllerClassNames.length; index++) {
                    loaded[index] = load(controllerClassNames[index]);
                }
                controllerTypes = loaded;
                controllersResolved = true;
            }
            return controllerTypes;
        }
    }

    /**
     * Resolves the drawing type once, and once only.
     *
     * <p>
     * Reached by name and resolved lazily, the way every other optional GregTech handle in this module is, so a
     * client without GregTech — or with a version that moved the class — simply has no rotor machines to offer
     * instead of failing to load. The answer is cached because the alternative is a class lookup on every
     * capability test, and a machine's classes never change within a session.
     * </p>
     */
    private Class<?> resolveTarget() {
        if (targetResolved) return targetType;
        synchronized (this) {
            if (!targetResolved) {
                Class<?> loaded = load(targetClassName);
                resolutionFailure = loaded == null ? targetClassName + " could not be loaded" : "";
                targetType = loaded;
                targetResolved = true;
            }
            return targetType;
        }
    }

    private static Class<?> load(String name) {
        try {
            return Class.forName(name, false, GtRotorOverlayCapability.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError missing) {
            return null;
        } catch (RuntimeException missing) {
            return null;
        }
    }
}

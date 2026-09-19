package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import dev.wikishot.selection.BlockPosition;

/**
 * The Forge of the Gods, running: the star, its rings and the beam — with the static ring casings gone.
 *
 * <h2>Why the rings would otherwise appear twice</h2>
 *
 * <p>
 * This is the one machine where adding the effect carrier to the built structure produces a visibly wrong
 * picture rather than a subtly wrong one. Read out of the {@code gregtech-5.09.54.91.jar} the pack actually
 * loads, which is where TecTech lives in GTNH 2.9.0-beta-1:
 * </p>
 *
 * <p>
 * <b>{@code MTEForgeOfGods.construct(trigger, hintsOnly)}</b> builds solid rings, and the trigger stack size is
 * the ring count:
 * </p>
 *
 * <pre>
 * buildPiece("main", trigger, hintsOnly, 63, 14, 1);
 * if (trigger.stackSize &gt; 1) buildPiece("second_ring", trigger, hintsOnly, 55, 11, -67);
 * if (trigger.stackSize &gt; 2) buildPiece("third_ring", trigger, hintsOnly, 47, 13, -76);
 * </pre>
 *
 * <p>
 * <b>{@code checkMachine}</b> shows what the running machine looks like instead. When
 * {@code data.isRenderActive()} it stops checking {@code main} and checks {@code beam_shaft} at {@code (63,14,1)}
 * plus {@code first_ring_air} at {@code (63,14,-59)}; at ring 2 it also checks {@code second_ring_air} at
 * {@code (55,11,-67)}, and at ring 3 {@code third_ring_air} at {@code (47,13,-76)}. In other words {@code main}
 * is the beam shaft <em>plus</em> the solid first ring, and a running machine keeps only the shaft.
 * </p>
 *
 * <p>
 * <b>{@code createRenderer()}</b> is what performs the change, and it is six steps: clear the render position,
 * place {@code TTCasingsContainer.forgeOfGodsRenderBlock} there, then — with
 * {@code RunnableMachineUpdate} disabled — {@code destroyFirstRing()} always, {@code destroySecondRing()} at ring
 * count 2 or 3 and {@code destroyThirdRing()} at ring count 3, then {@code setRenderRotation(getRotation(),
 * getDirection())} on the TileEntity it created, then {@code updateRenderer()}. Each {@code destroy*Ring} is a
 * single call: {@code buildPiece("<n>_ring_air", null, false, a, b, c)} with the offsets above.
 * </p>
 *
 * <p>
 * So without this step a three-ring preview would draw three solid casing rings from {@code construct} and three
 * rotating light rings from {@code RenderForgeOfGods}, occupying the same space. This effect reproduces
 * {@code createRenderer}'s sequence exactly, using the machine's own structure pieces with the machine's own
 * names and offsets, before anything is frozen — so what {@link SyntheticBlockScene} stores is the running world,
 * not a stopped world with a correction applied at draw time.
 * </p>
 *
 * <h2>Why this is an adapter and not a call</h2>
 *
 * <p>
 * {@code createRenderer()} is private, and the branch that decides how many rings to remove reads
 * {@code data.getRingAmount()}, which only {@code checkMachine} ever writes and only from
 * {@code data.isUpgradeActive(ForgeOfGodsUpgrade.CD)} and {@code .END}. Reaching it honestly would mean faking an
 * upgrade tree, an internal battery and a server-side structure check — state that cannot be forged safely. The
 * ring count here comes from the structure variant instead, which is the same number {@code construct} used to
 * decide which rings to build, so the removed rings and the built rings always agree.
 * </p>
 *
 * <h2>Orientation comes from the machine, never from a constant</h2>
 *
 * <p>
 * {@code createRenderer()}'s fifth step, {@code tile.setRenderRotation(getRotation(), getDirection())}, is what
 * puts the star in the same frame as the structure — and it is the step this effect originally lost. Read out of
 * {@code TileEntityForgeOfGods.setRenderRotation}, the {@code Rotation} argument is <em>ignored entirely</em> and
 * the whole orientation is derived from the {@code ForgeDirection}:
 * </p>
 *
 * <pre>
 * rotAngle = SOUTH, NORTH -&gt; 90 | WEST -&gt; 0 | EAST -&gt; 180 | UP, DOWN -&gt; -90
 * rotAxisX = 0
 * rotAxisY = direction.offsetZ + direction.offsetX
 * rotAxisZ = direction.offsetY
 * </pre>
 *
 * <p>
 * {@code RenderForgeOfGods} then applies {@code rotate(rotAngle * PI / 180, rotAxisX, rotAxisY, rotAxisZ)} to both
 * the beam matrix and the ring matrix, so those four numbers <em>are</em> the effect's orientation. They are
 * persisted as {@code FOG:ROT_ANGLE} and {@code FOG:ROT_AXIS_X/Y/Z}, and
 * {@code TileEntityForgeOfGods.readFromNBT} reads all four unconditionally — a missing key reads back as zero and
 * leaves a degenerate axis, so they cannot simply be left out either.
 * </p>
 *
 * <p>
 * They are therefore taken from the machine: the native {@code setRenderRotation} is called first and its result
 * is <em>read back off the TileEntity</em> and written into the frozen state. The switch above is reproduced only
 * as a fallback for when the TileEntity cannot be read, and a disagreement between the two is reported rather
 * than silently preferred, so a future change to that table shows up as a note instead of as a rotated star.
 * </p>
 *
 * <h2>Three is a hard ceiling</h2>
 *
 * <p>
 * {@code TileEntityForgeOfGods.getLensDistance(int)} and {@code getLenRadius(int)} are {@code tableswitch} over
 * {@code 0..2} and throw {@code IllegalStateException} otherwise; both are called with {@code ringCount - 1}.
 * {@code construct} also treats every stack size above 2 identically, so the variant sweep can only ever offer
 * 1, 2 and 3. A four is rejected here as well, loudly, because the alternative is an exception several frames
 * later with nothing to say where the four came from.
 * </p>
 */
final class ForgeOfGodsRunningEffect implements MultiblockRunningEffect {

    static final String CONTROLLER_CLASS = "tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods";
    static final String RENDERER_CLASS = "tectech.thing.block.RenderForgeOfGods";

    /** {@code destroyFirstRing()}, verbatim. Always applied: {@code main} always contains the first ring. */
    static final String PIECE_FIRST_RING_AIR = "first_ring_air";
    static final int FIRST_RING_A = 63;
    static final int FIRST_RING_B = 14;
    static final int FIRST_RING_C = -59;
    /** {@code destroySecondRing()}, verbatim. Applied at ring count 2 and 3. */
    static final String PIECE_SECOND_RING_AIR = "second_ring_air";
    static final int SECOND_RING_A = 55;
    static final int SECOND_RING_B = 11;
    static final int SECOND_RING_C = -67;
    /** {@code destroyThirdRing()}, verbatim. Applied at ring count 3 only. */
    static final String PIECE_THIRD_RING_AIR = "third_ring_air";
    static final int THIRD_RING_A = 47;
    static final int THIRD_RING_B = 13;
    static final int THIRD_RING_C = -76;

    /** {@code getRenderPos()}: the controller position plus this many blocks along its relative back. */
    static final int RENDER_POS_DISTANCE = 122;

    /** The machine's own names for the pieces above, checked against the constants when they are readable. */
    private static final String[][] PIECE_FIELDS = { { "STRUCTURE_PIECE_FIRST_RING_AIR", PIECE_FIRST_RING_AIR },
        { "STRUCTURE_PIECE_SECOND_RING_AIR", PIECE_SECOND_RING_AIR },
        { "STRUCTURE_PIECE_THIRD_RING_AIR", PIECE_THIRD_RING_AIR } };

    /** Base structure only: {@code first_ring} built, no upgrade owned. */
    static final int RING_COUNT_BASE = 1;
    /** {@code second_ring} built; requires the {@code CD} upgrade. */
    static final int RING_COUNT_SECOND = 2;
    /** {@code third_ring} built; requires the {@code END} upgrade. This is the maximum. */
    static final int RING_COUNT_THIRD = 3;

    static final int MIN_RING_COUNT = RING_COUNT_BASE;
    static final int MAX_RING_COUNT = RING_COUNT_THIRD;

    /**
     * The TileEntity defaults to radius 32, which is the in-game star size at full upgrade. Twelve is a
     * deliberate display choice: it keeps the star, its first ring and the beam inside one frame at a size where
     * the surface detail is still visible. It is independent of ring count — {@code ForgeOfGodsData.starSize} is
     * its own value ({@code DEFAULT_STAR_SIZE} 20) and is not derived from the structure.
     */
    static final float FROZEN_STAR_RADIUS = 12.0F;
    /** The TileEntity's own default; rotation speed only scales a phase this module does not advance. */
    private static final float FROZEN_ROTATION_SPEED = 10.0F;
    static final double FRAME_RADIUS = 26.0D;

    @Override
    public String id() {
        return "forge_of_gods";
    }

    @Override
    public String controllerClassName() {
        return CONTROLLER_CLASS;
    }

    @Override
    public String rendererClassName() {
        return RENDERER_CLASS;
    }

    @Override
    public String unavailableReason() {
        if (renderBlock() == null) {
            return "TTCasingsContainer." + GtNativeEffectAccess.FORGE_OF_GODS_RENDER_BLOCK_FIELD + " is not available";
        }
        if (!GtNativeEffectAccess.classPresent(GtNativeEffectAccess.FORGE_OF_GODS_TILE_CLASS)) {
            return GtNativeEffectAccess.FORGE_OF_GODS_TILE_CLASS + " is not loadable";
        }
        if (!NativeStructurePieceAccess.available()) {
            // Without this the rings cannot be removed, and a duplicated ring is worse than no effect at all.
            return "the machine's own structure pieces cannot be applied, so the static rings could not be "
                + "removed: "
                + NativeStructurePieceAccess.unavailableReason();
        }
        String mismatch = pieceNameMismatch();
        if (mismatch != null) return mismatch;
        return null;
    }

    @Override
    public void install(MultiblockEffectInstallation installation) {
        installation.stage(MultiblockEffectInstallation.STAGE_RESOLVE_EFFECT);
        String unavailable = unavailableReason();
        if (unavailable != null) throw new IllegalStateException(unavailable);
        Block renderBlock = renderBlock();
        int ringCount = installation.parameters().triggerStackSize;
        if (ringCount < MIN_RING_COUNT || ringCount > MAX_RING_COUNT) {
            throw new IllegalStateException(
                "Structure variant " + ringCount
                    + " is not a legal Forge of Gods ring count; TileEntityForgeOfGods.getLensDistance only "
                    + "accepts ring counts "
                    + MIN_RING_COUNT
                    + ".."
                    + MAX_RING_COUNT);
        }
        installation.noteCompatibilityAdapter(
            "MTEForgeOfGods.createRenderer() is private and its ring branch reads an upgrade-driven ring amount; "
                + "this effect reproduces its sequence with the machine's own render block and its own "
                + "first/second/third_ring_air pieces at the same offsets");

        installation.stage(MultiblockEffectInstallation.STAGE_PLACE_CARRIER);
        PreviewStructureFacing facing = installation.facing();
        installation.note("orientation: " + facing);
        BlockPosition renderPos = renderPosition(installation, facing);
        // createRenderer() clears the position before placing, and so does this: whatever the structure put
        // there has to go, TileEntity included, or the render block would inherit a stale neighbour's state.
        installation.clear(renderPos.x, renderPos.y, renderPos.z);
        TileEntity carrier = installation.place(renderPos.x, renderPos.y, renderPos.z, renderBlock, 0);

        installation.stage(MultiblockEffectInstallation.STAGE_DISCOVER_CARRIER);
        if (carrier == null) {
            throw new IllegalStateException(
                "Placing " + GtNativeEffectAccess.blockClassName(renderBlock) + " created no TileEntity");
        }
        if (!GtNativeEffectAccess.FORGE_OF_GODS_TILE_CLASS.equals(
            carrier.getClass()
                .getName())) {
            throw new IllegalStateException(
                "Forge of Gods render block created " + carrier.getClass()
                    .getName() + " instead of " + GtNativeEffectAccess.FORGE_OF_GODS_TILE_CLASS);
        }

        // The ring removal, in createRenderer()'s own order and with its own switch on the ring count.
        installation.stage(MultiblockEffectInstallation.STAGE_HIDE_STRUCTURE);
        int hidden = installation.buildPiece(PIECE_FIRST_RING_AIR, FIRST_RING_A, FIRST_RING_B, FIRST_RING_C);
        if (ringCount >= RING_COUNT_SECOND) {
            hidden += installation.buildPiece(PIECE_SECOND_RING_AIR, SECOND_RING_A, SECOND_RING_B, SECOND_RING_C);
        }
        if (ringCount >= RING_COUNT_THIRD) {
            hidden += installation.buildPiece(PIECE_THIRD_RING_AIR, THIRD_RING_A, THIRD_RING_B, THIRD_RING_C);
        }
        installation.note("static ring casings removed: " + hidden + " block(s) for " + ringCount + " ring(s)");

        installation.stage(MultiblockEffectInstallation.STAGE_APPLY_EFFECT_STATE);
        // The native call first, then its own answer read back off the TileEntity and written into the frozen
        // state. Order matters: applyState merges these keys over whatever writeToNBT produced, so applying a
        // fixed identity rotation here instead of the machine's own answer is precisely what would discard
        // setRenderRotation and leave the star drawn in the zero-angle (WEST) frame while the structure stood in
        // the SOUTH one.
        float[] renderRotation = applyRenderRotation(installation, carrier, facing);
        NBTTagCompound state = runningState(ringCount);
        writeRenderRotation(state, renderRotation);
        // RenderForgeOfGods advances the star's own rotation while drawing it, so the carrier is restored before
        // every frame; the structure around it is not.
        installation.applyState(carrier, state, true);

        double radius = FRAME_RADIUS;
        installation.declareRenderBounds(
            renderPos.x - radius,
            renderPos.y - radius,
            renderPos.z - radius,
            renderPos.x + radius + 1.0D,
            renderPos.y + radius + 1.0D,
            renderPos.z + radius + 1.0D);
    }

    /**
     * The star's frozen state, verified against {@code TileEntityForgeOfGods.readFromNBT}.
     *
     * <p>
     * Every float key is written, including the rotation axis, because {@code readFromNBT} reads them
     * unconditionally: a missing key would be read as zero and leave the star with a degenerate rotation axis
     * rather than with the TileEntity's own default of {@code (1, 0, 0)}. The star colour key is deliberately
     * omitted — {@code readFromNBT} only overrides the colour when the key is present, so leaving it out keeps
     * the machine's own default palette. The rotation keys are then overwritten by
     * {@link #writeRenderRotation(NBTTagCompound, float[])} with whatever the machine itself answered.
     * </p>
     *
     * <p>
     * {@code FOG:RINGS} is the key that carries the ring count. It is written as-is and trusted:
     * {@code readFromNBT} clamps it up to 1 but not down from above, so an out-of-range value here would only
     * surface later as the {@code IllegalStateException} {@code getLensDistance} throws, several frames away from
     * where the four came from. The range check is repeated here rather than trusted for exactly that reason.
     * </p>
     */
    static NBTTagCompound runningState(int ringCount) {
        if (ringCount < MIN_RING_COUNT || ringCount > MAX_RING_COUNT) {
            throw new IllegalArgumentException(
                "Forge of Gods ring count must be within [" + MIN_RING_COUNT
                    + ", "
                    + MAX_RING_COUNT
                    + "]: "
                    + ringCount);
        }
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setFloat("FOG:RADIUS", FROZEN_STAR_RADIUS);
        nbt.setInteger("FOG:RINGS", ringCount);
        nbt.setFloat("FOG:ROTATION", FROZEN_ROTATION_SPEED);
        nbt.setFloat("FOG:ROT_ANGLE", 0.0F);
        nbt.setFloat("FOG:ROT_AXIS_X", 1.0F);
        nbt.setFloat("FOG:ROT_AXIS_Y", 0.0F);
        nbt.setFloat("FOG:ROT_AXIS_Z", 0.0F);
        return nbt;
    }

    /**
     * {@code MTEForgeOfGods.getRenderPos()}, reproduced: the controller's coordinates plus 122 blocks along
     * {@code getExtendedFacing().getRelativeBackInWorld()}.
     */
    private static BlockPosition renderPosition(MultiblockEffectInstallation installation,
        PreviewStructureFacing facing) {
        ForgeDirection back = facing.relativeBack;
        BlockPosition controller = installation.controllerPosition();
        return new BlockPosition(
            controller.x + RENDER_POS_DISTANCE * back.offsetX,
            controller.y + RENDER_POS_DISTANCE * back.offsetY,
            controller.z + RENDER_POS_DISTANCE * back.offsetZ);
    }

    /**
     * {@code createRenderer()}'s {@code setRenderRotation(getRotation(), getDirection())}, and its answer.
     *
     * <p>
     * The call is made against the machine's own facing, then the four values it produced are read straight back
     * off the TileEntity. Reading back rather than recomputing is what keeps this honest: the numbers written
     * into the frozen state are the ones TecTech's own code chose, not WikiShot's reading of its switch table.
     * </p>
     *
     * <p>
     * The reproduction is used only when the native path cannot be reached, and a disagreement between the two is
     * noted. Neither failure is fatal — a star in the wrong frame is worth reporting, but it is not worth losing
     * the whole running preview over.
     * </p>
     *
     * @return {@code {rotAngle, rotAxisX, rotAxisY, rotAxisZ}}
     */
    private static float[] applyRenderRotation(MultiblockEffectInstallation installation, TileEntity carrier,
        PreviewStructureFacing facing) {
        float[] reproduced = reproduceRenderRotation(facing.direction);
        boolean applied = false;
        try {
            for (Method method : carrier.getClass()
                .getMethods()) {
                if (!"setRenderRotation".equals(method.getName()) || method.getParameterTypes().length != 2) continue;
                method.invoke(carrier, facing.rotation, facing.direction);
                applied = true;
                break;
            }
            if (!applied) {
                installation.note(
                    "TileEntityForgeOfGods.setRenderRotation is missing; the star orientation is reproduced from "
                        + facing.direction);
                return reproduced;
            }
            float[] native_ = readRenderRotation(carrier);
            if (native_ == null) {
                installation.note(
                    "setRenderRotation ran but its result could not be read back; the star orientation is "
                        + "reproduced from "
                        + facing.direction);
                return reproduced;
            }
            if (!Arrays.equals(native_, reproduced)) {
                // Not an error: the machine is the authority. It does mean the table in this file has drifted
                // from TecTech's, which is worth saying out loud while it is still only a note.
                installation.note(
                    "setRenderRotation returned " + Arrays.toString(native_)
                        + " where this effect expected "
                        + Arrays.toString(reproduced)
                        + " for "
                        + facing.direction
                        + "; using the machine's own value");
            }
            return native_;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            installation.note(
                "setRenderRotation could not be applied, the star orientation is reproduced from " + facing.direction
                    + ": "
                    + GtMultiblockAccess.unwrap(failure));
            return reproduced;
        }
    }

    /** Reads the four rotation fields the renderer consumes back off the carrier. */
    private static float[] readRenderRotation(TileEntity carrier) {
        try {
            Class<?> type = carrier.getClass();
            return new float[] { (Float) type.getMethod("getRotAngle")
                .invoke(carrier),
                (Float) type.getMethod("getRotAxisX")
                    .invoke(carrier),
                (Float) type.getMethod("getRotAxisY")
                    .invoke(carrier),
                (Float) type.getMethod("getRotAxisZ")
                    .invoke(carrier) };
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
            return null;
        }
    }

    /**
     * {@code TileEntityForgeOfGods.setRenderRotation}, reproduced, for when the native call cannot be reached.
     *
     * <p>
     * Verbatim from the shipped jar: the {@code Rotation} argument is not read at all, the angle comes from a
     * switch over the direction, and the axis is {@code (0, offsetZ + offsetX, offsetY)}.
     * </p>
     */
    static float[] reproduceRenderRotation(ForgeDirection direction) {
        float angle;
        switch (direction) {
            case SOUTH:
            case NORTH:
                angle = 90.0F;
                break;
            case WEST:
                angle = 0.0F;
                break;
            case EAST:
                angle = 180.0F;
                break;
            case UP:
            case DOWN:
                angle = -90.0F;
                break;
            default:
                angle = 0.0F;
        }
        return new float[] { angle, 0.0F, direction.offsetZ + direction.offsetX, direction.offsetY };
    }

    /** Writes the four values the renderer reads, under the keys {@code readFromNBT} reads unconditionally. */
    static void writeRenderRotation(NBTTagCompound nbt, float[] rotation) {
        nbt.setFloat("FOG:ROT_ANGLE", rotation[0]);
        nbt.setFloat("FOG:ROT_AXIS_X", rotation[1]);
        nbt.setFloat("FOG:ROT_AXIS_Y", rotation[2]);
        nbt.setFloat("FOG:ROT_AXIS_Z", rotation[3]);
    }

    /**
     * Compares the hard-coded piece names against the machine's own constants.
     *
     * <p>
     * They are {@code protected static final String} on {@code MTEForgeOfGods}, so a pack update that renames a
     * piece is visible here rather than at the moment this effect airs out the wrong part of a machine. A field
     * that cannot be read at all is not treated as a mismatch: the constants below were read from the shipped
     * jar and are the fallback, not a guess.
     * </p>
     *
     * @return a readable mismatch description, or {@code null} when the names agree or cannot be checked
     */
    private static String pieceNameMismatch() {
        Class<?> controller;
        try {
            controller = Class.forName(CONTROLLER_CLASS, false, ForgeOfGodsRunningEffect.class.getClassLoader());
        } catch (ClassNotFoundException | RuntimeException | LinkageError absent) {
            return CONTROLLER_CLASS + " is not loadable";
        }
        for (String[] pair : PIECE_FIELDS) {
            try {
                Field field = controller.getDeclaredField(pair[0]);
                field.setAccessible(true);
                Object value = field.get(null);
                if (value instanceof String && !pair[1].equals(value)) {
                    return "MTEForgeOfGods." + pair[0]
                        + " is now \""
                        + value
                        + "\" but this effect was verified against \""
                        + pair[1]
                        + "\"";
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
                GtMultiblockAccess.logOnce(
                    "forge-of-gods-piece-" + pair[0],
                    "Forge of Gods structure piece constant could not be checked, using the verified literal: "
                        + "field={}, literal={}",
                    pair[0],
                    pair[1]);
            }
        }
        return null;
    }

    private static Block renderBlock() {
        return GtNativeEffectAccess
            .block(GtNativeEffectAccess.TECTECH_CASINGS_CLASS, GtNativeEffectAccess.FORGE_OF_GODS_RENDER_BLOCK_FIELD);
    }
}

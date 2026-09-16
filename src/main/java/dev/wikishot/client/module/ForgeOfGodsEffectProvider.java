package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * The Forge of Gods' star, ring and beam, drawn by TecTech's own {@code RenderForgeOfGods}.
 *
 * <p>
 * The effect carrier is {@code TileEntityForgeOfGods}, created by {@code TTCasingsContainer.forgeOfGodsRenderBlock}.
 * Unlike the nano forge, the controller's {@code construct} does <em>not</em> place that block: only the private
 * {@code createRenderer()}, reached from {@code checkMachine()} once the structure, the internal battery and the
 * {@code rendererDisabled} flag all agree, ever does. {@code createRenderer} itself is three steps — clear the
 * position, place {@code forgeOfGodsRenderBlock}, then push ring count, star radius, rotation speed, colour and
 * structure rotation into the TileEntity it created — and every one of those values has a public setter and an
 * NBT key.
 * </p>
 *
 * <p>
 * This provider performs the second and third of those steps and skips the first, because there is no structure
 * to clear. That is the compatibility adapter for this subject, and it is narrow on purpose: it prepares native
 * state and places a native block, and everything after that is TecTech's own code. It draws nothing.
 * </p>
 *
 * <p>
 * Framing is an explicit override. The TileEntity's own {@code getRenderBoundingBox()} is the position expanded
 * by 122 blocks on every axis — the real machine puts the star 122 blocks behind its controller — which is a
 * correct culling box and a useless camera hint: framing it would shrink the star to a few pixels. The box below
 * is sized from the frozen star radius instead.
 * </p>
 *
 * <h2>Ring count is a real machine state, not a display knob</h2>
 *
 * <p>
 * Verified against the {@code gregtech-5.09.54.91.jar} actually enabled in the GTNH instance, which is where
 * TecTech lives in 2.9.0-beta-1 (there is no separate TecTech jar). {@code MTEForgeOfGods.checkMachine()} is the
 * only writer of {@code ForgeOfGodsData.ringAmount}, and it derives it solely from structure:
 * </p>
 *
 * <ul>
 * <li>{@code first_ring} is part of the base structure and is always built, so an un-upgraded machine is
 * <b>1 ring</b> ({@code ForgeOfGodsData.DEFAULT_RING_AMOUNT}).</li>
 * <li>{@code isUpgradeActive(ForgeOfGodsUpgrade.CD)} plus a built {@code second_ring} gives <b>2 rings</b>.</li>
 * <li>{@code isUpgradeActive(ForgeOfGodsUpgrade.END)} plus a built {@code third_ring} gives <b>3 rings</b>.</li>
 * </ul>
 *
 * <p>
 * {@code updateRenderer()} then copies that straight through: {@code tile.setRingCount(data.getRingAmount())}.
 * {@code RenderForgeOfGods} draws {@code ringOne} unconditionally and adds {@code ringTwo} / {@code ringThree}
 * when the count is above 1 / 2, and the beam buffer gains one lens element per ring.
 * </p>
 *
 * <p>
 * Three is a hard ceiling, not a soft one: {@code TileEntityForgeOfGods.getLensDistance(int)} and
 * {@code getLenRadius(int)} are {@code tableswitch} over 0..2 and throw {@code IllegalStateException} on anything
 * else, and both are called with {@code ringCount - 1}. {@code readFromNBT} clamps the low end to 1. There is no
 * four-ring state in this version.
 * </p>
 *
 * <p>
 * So this file exposes one provider per real state. {@code forge_of_gods/active} keeps its id — recent-subject and
 * export history depend on it — and now maps to the second-ring state, which is the smallest state that is not
 * the visibly truncated one-ring silhouette.
 * </p>
 */
final class ForgeOfGodsEffectProvider implements MultiblockEffectProvider {

    /** Base structure only: {@code first_ring} built, no upgrade owned. */
    static final int RING_COUNT_BASE = 1;
    /** {@code second_ring} built; requires the {@code CD} upgrade. */
    static final int RING_COUNT_SECOND = 2;
    /** {@code third_ring} built; requires the {@code END} upgrade. This is the maximum. */
    static final int RING_COUNT_THIRD = 3;

    static final int MIN_RING_COUNT = RING_COUNT_BASE;
    static final int MAX_RING_COUNT = RING_COUNT_THIRD;

    private static final String ACTIVE_SUBJECT_ID = "forge_of_gods/active";
    /**
     * The state {@code forge_of_gods/active} resolves to. Kept as a named constant rather than a literal so the
     * mapping survives future edits: the id is frozen for compatibility, the state behind it is not.
     */
    private static final int ACTIVE_RING_COUNT = RING_COUNT_SECOND;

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

    private final int ringCount;
    private final MultiblockEffectDescriptor descriptor;

    private ForgeOfGodsEffectProvider(String subjectId, String exportFileStem, String englishName, String chineseName,
        int ringCount, String... extraAliases) {
        if (ringCount < MIN_RING_COUNT || ringCount > MAX_RING_COUNT) {
            throw new IllegalArgumentException(
                "Forge of Gods ring count must be within [" + MIN_RING_COUNT
                    + ", "
                    + MAX_RING_COUNT
                    + "]: "
                    + ringCount);
        }
        this.ringCount = ringCount;
        this.descriptor = new MultiblockEffectDescriptor(
            subjectId,
            exportFileStem,
            englishName,
            chineseName,
            "tectech",
            "tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods",
            GtNativeEffectAccess.FORGE_OF_GODS_TILE_CLASS,
            "tectech.thing.block.RenderForgeOfGods",
            aliases(ringCount, extraAliases),
            Arrays.asList("multiblock", "effect", "tectech"));
    }

    static ForgeOfGodsEffectProvider active() {
        return new ForgeOfGodsEffectProvider(
            ACTIVE_SUBJECT_ID,
            "forge_of_gods-active",
            "Forge of the Gods (running)",
            "神之锻炉 · 运行特效",
            ACTIVE_RING_COUNT,
            "two rings",
            "二环");
    }

    /** The un-upgraded machine: {@code first_ring} only. */
    static ForgeOfGodsEffectProvider baseStructure() {
        return new ForgeOfGodsEffectProvider(
            "forge_of_gods/t1_active",
            "forge_of_gods-t1-active",
            "Forge of the Gods (base, 1 ring)",
            "神之锻炉 · 一环（基础结构）",
            RING_COUNT_BASE,
            "one ring",
            "一环");
    }

    /** {@code CD} upgrade with {@code second_ring} built. */
    static ForgeOfGodsEffectProvider secondRing() {
        return new ForgeOfGodsEffectProvider(
            "forge_of_gods/t2_active",
            "forge_of_gods-t2-active",
            "Forge of the Gods (second ring, 2 rings)",
            "神之锻炉 · 二环（第二环）",
            RING_COUNT_SECOND,
            "two rings",
            "二环");
    }

    /** {@code END} upgrade with {@code third_ring} built — the maximum this version can draw. */
    static ForgeOfGodsEffectProvider thirdRing() {
        return new ForgeOfGodsEffectProvider(
            "forge_of_gods/t3_active",
            "forge_of_gods-t3-active",
            "Forge of the Gods (third ring, 3 rings)",
            "神之锻炉 · 三环（第三环）",
            RING_COUNT_THIRD,
            "three rings",
            "三环");
    }

    @Override
    public MultiblockEffectDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public String unavailableReason() {
        if (renderBlock() == null) {
            return "TTCasingsContainer." + GtNativeEffectAccess.FORGE_OF_GODS_RENDER_BLOCK_FIELD + " is not available";
        }
        if (!GtNativeEffectAccess.classPresent(GtNativeEffectAccess.FORGE_OF_GODS_TILE_CLASS)) {
            return GtNativeEffectAccess.FORGE_OF_GODS_TILE_CLASS + " is not loadable";
        }
        return null;
    }

    @Override
    public BlockScene buildScene(PreviewActivationHarness harness) {
        harness.stage(PreviewActivationHarness.STAGE_RESOLVE_NATIVE);
        Block renderBlock = renderBlock();
        if (renderBlock == null) throw new IllegalStateException(unavailableReason());
        harness.noteCompatibilityAdapter(
            "MTEForgeOfGods.createRenderer() is private and requires a complete structure and battery; "
                + "this subject places the same native render block and freezes the same public fields instead");

        harness.stage(PreviewActivationHarness.STAGE_PLACE_EFFECT_BLOCK);
        BlockPosition origin = new BlockPosition(0, 64, 0);
        TileEntity carrier = harness.place(origin.x, origin.y, origin.z, renderBlock, 0);

        harness.stage(PreviewActivationHarness.STAGE_DISCOVER_EFFECT_CARRIER);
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

        harness.stage(PreviewActivationHarness.STAGE_FREEZE);
        harness.freeze(carrier, frozenState());

        return harness.build(
            origin,
            origin,
            new Bounds3d(
                -FRAME_RADIUS,
                -FRAME_RADIUS,
                -FRAME_RADIUS,
                FRAME_RADIUS + 1.0D,
                FRAME_RADIUS + 1.0D,
                FRAME_RADIUS + 1.0D),
            descriptor.rendererClassName());
    }

    /**
     * Verified against {@code TileEntityForgeOfGods.readFromNBT}.
     *
     * <p>
     * Every float key is written, including the rotation axis, because {@code readFromNBT} reads them
     * unconditionally: a missing key would be read as zero and leave the star with a degenerate rotation axis
     * rather than with the TileEntity's own default of {@code (1, 0, 0)}. The star colour key is deliberately
     * omitted — {@code readFromNBT} only overrides the colour when the key is present, so leaving it out keeps
     * the machine's own default palette.
     * </p>
     *
     * <p>
     * {@code FOG:RINGS} is the one key that differs between subjects. It is written as-is and trusted:
     * {@code readFromNBT} clamps it up to 1 but not down from above, so an out-of-range value here would only
     * surface later as the {@code IllegalStateException} {@code getLensDistance} throws. The constructor range
     * check is what keeps that from happening.
     * </p>
     */
    private NBTTagCompound frozenState() {
        return runningState(ringCount);
    }

    /**
     * The same state, for a caller that knows its own ring count.
     *
     * <p>
     * Shared with {@link ForgeOfGodsRunningEffect}, which installs the star into the formal module's real
     * structure. The range check is repeated here rather than trusted, because it is the only thing standing
     * between an out-of-range ring count and the {@code IllegalStateException} {@code getLensDistance} throws
     * several frames later, where nothing would say where the four came from.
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

    private static List<String> aliases(int ringCount, String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList("forge of gods", "godforge", "star", "神之锻炉", "恒星", "锻炉", ringCount + " ring"));
        for (String alias : extraAliases) {
            if (alias != null && !alias.trim()
                .isEmpty()) {
                aliases.add(alias.trim());
            }
        }
        return aliases;
    }

    private static Block renderBlock() {
        return GtNativeEffectAccess
            .block(GtNativeEffectAccess.TECTECH_CASINGS_CLASS, GtNativeEffectAccess.FORGE_OF_GODS_RENDER_BLOCK_FIELD);
    }
}

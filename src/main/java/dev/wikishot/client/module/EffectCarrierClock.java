package dev.wikishot.client.module;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import dev.wikishot.WikiShot;
import dev.wikishot.client.render.RenderClock;

/**
 * Hands the render clock to the effect TileEntities that keep time of their own, before an export draws them.
 *
 * <p>
 * Most native effects read the world time or GregTech's animation counter, which {@link RenderClock} already holds.
 * These do not: the Nano Forge advances a timer by the wall clock, the Forge of Gods cycles its star colour by it,
 * the Eye of Harmony picks its planets with an unseeded generator, and the Space Elevator's climber moves only when
 * its TileEntity ticks.
 * </p>
 */
final class EffectCarrierClock {

    private static final String NANO_FORGE = "gregtech.common.tileentities.render.RenderingTileEntityNanoForge";
    private static final String FORGE_OF_GODS = "tectech.thing.block.TileEntityForgeOfGods";
    private static final String EYE_OF_HARMONY = "tectech.thing.block.TileEntityEyeOfHarmony";
    private static final String QUANTUM_BRIDGE = "appeng.tile.qnb.TileQuantumBridge";
    private static final String ELEVATOR_CABLE = "gtnhintergalactic.tile.TileEntitySpaceElevatorCable";
    private static final float NANO_FORGE_START_SECONDS = 40.0F;
    /** How far below its parked height the climber goes: down to just above the tower, inside the picture. */
    private static final float CLIMBER_TRAVEL = 25.0F;
    /** One trip down and up, which is also one cycle of the cable's glow. */
    private static final int CLIMBER_LOOP_TICKS = 60;
    private static final long PLANET_SEED = 6000L;

    private EffectCarrierClock() {}

    /** Does nothing unless an export holds the clock, so a live preview keeps moving as it did. */
    static void prepare(World world, List<TileEntity> tiles) {
        if (!RenderClock.isHeld()) return;
        // Renderers that ask the level's own record rather than the world, for the same moment.
        world.getWorldInfo()
            .incrementTotalWorldTime(RenderClock.worldTime());
        try {
            quantumBridges(world, tiles);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            WikiShot.LOG.warn("Quantum bridge state not applied: {}", failure.toString());
        }
        for (TileEntity tile : tiles) {
            String name = tile.getClass()
                .getName();
            try {
                if (NANO_FORGE.equals(name)) nanoForge(tile);
                else if (FORGE_OF_GODS.equals(name)) set(tile, "lastColorUpdateTime", 0L);
                else if (EYE_OF_HARMONY.equals(name)) eyeOfHarmony(tile);
                else if (ELEVATOR_CABLE.equals(name)) climber(tile);
                else if (DraconicReactorEffects.CORE.equals(name) || DraconicReactorEffects.isPart(tile)) {
                    DraconicReactorEffects.advance(tile);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn("Effect clock not applied, this picture may differ between runs: {}", name, failure);
            }
        }
    }

    /**
     * A quantum bridge keeps its formed and powered flags only in memory, so a copy of the world has them unset.
     * Bridges whose block data is 1 are restored to what the cluster calculator gives them: the side number in the
     * 3x3 layout, the corner flag on the four corners, and the powered flag.
     */
    private static void quantumBridges(World world, List<TileEntity> tiles) throws ReflectiveOperationException {
        List<TileEntity> bridges = new ArrayList<>();
        for (TileEntity tile : tiles) {
            if (QUANTUM_BRIDGE.equals(
                tile.getClass()
                    .getName())
                && world.getBlockMetadata(tile.xCoord, tile.yCoord, tile.zCoord) == 1) {
                bridges.add(tile);
            }
        }
        if (bridges.isEmpty()) return;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (TileEntity tile : bridges) {
            minX = Math.min(minX, tile.xCoord);
            minY = Math.min(minY, tile.yCoord);
            minZ = Math.min(minZ, tile.zCoord);
            maxX = Math.max(maxX, tile.xCoord);
            maxY = Math.max(maxY, tile.yCoord);
            maxZ = Math.max(maxZ, tile.zCoord);
        }
        int sizeY = maxY - minY + 1;
        int sizeZ = maxZ - minZ + 1;
        for (TileEntity tile : bridges) {
            int number = ((tile.xCoord - minX) * sizeY + (tile.yCoord - minY)) * sizeZ + (tile.zCoord - minZ) + 1;
            int flags = number == 1 || number == 3 || number == 7 || number == 9 ? 16 | number : number;
            Field constructed = tile.getClass()
                .getDeclaredField("constructed");
            constructed.setAccessible(true);
            constructed.setByte(tile, (byte) (flags | 64));
        }
    }

    /** A last drawing time long ago makes the renderer take no time as passed, leaving the timer set here. */
    private static void nanoForge(TileEntity tile) throws ReflectiveOperationException {
        tile.getClass()
            .getMethod("setLastSystemTime", long.class)
            .invoke(tile, 0L);
        tile.getClass()
            .getMethod("setTimer", float.class)
            .invoke(tile, NANO_FORGE_START_SECONDS + RenderClock.tick() / 20.0F);
    }

    /**
     * The game's own trip takes the climber 250 blocks up and out of the picture, over half a minute. The preview
     * instead sends it down from where it is parked and back, quickly enough to be seen.
     */
    private static void climber(TileEntity tile) throws ReflectiveOperationException {
        double phase = 2.0D * Math.PI * RenderClock.tick() / CLIMBER_LOOP_TICKS;
        tile.getClass()
            .getField("currentHeight")
            .setFloat(tile, (float) (-CLIMBER_TRAVEL * (1.0D - Math.cos(phase)) / 2.0D));
        RenderClock.preferLoop(CLIMBER_LOOP_TICKS);
    }

    /**
     * Fills in the planets the way {@code TileEntityEyeOfHarmony.generateImportantInfo} does, from a fixed seed, so the
     * renderer finds them already chosen.
     */
    @SuppressWarnings("unchecked")
    private static void eyeOfHarmony(TileEntity tile) throws ReflectiveOperationException {
        Method orbiting = tile.getClass()
            .getMethod("getOrbitingObjects");
        List<Object> objects = (List<Object>) orbiting.invoke(tile);
        if (!objects.isEmpty()) return;
        Field planetsField = tile.getClass()
            .getDeclaredField("PLANETS");
        planetsField.setAccessible(true);
        Map<String, Block> planets = (Map<String, Block>) planetsField.get(null);
        List<String> names = new ArrayList<>(planets.keySet());
        Collections.sort(names);
        Random random = new Random(PLANET_SEED);
        Collections.shuffle(names, random);
        long tier = (Long) tile.getClass()
            .getMethod("getTier")
            .invoke(tile);
        Class<?> type = Class.forName(
            EYE_OF_HARMONY + "$OrbitingObject",
            true,
            tile.getClass()
                .getClassLoader());
        Constructor<?> create = type
            .getConstructor(Block.class, float.class, float.class, float.class, float.class, float.class, float.class);
        for (int index = 0; index <= tier && index < names.size(); index++) {
            float xAngle = between(random, -30.0F, 30.0F);
            float zAngle = between(random, -30.0F, 30.0F);
            float distance = index + 2 + between(random, -0.2F, 0.2F);
            float scale = between(random, 0.2F, 0.9F);
            float rotationSpeed = between(random, 0.5F, 1.5F);
            float orbitSpeed = between(random, 0.5F, 1.5F);
            objects.add(
                create.newInstance(
                    planets.get(names.get(index)),
                    distance,
                    rotationSpeed,
                    orbitSpeed,
                    xAngle,
                    zAngle,
                    scale));
        }
    }

    private static float between(Random random, float low, float high) {
        return low + random.nextFloat() * (high - low);
    }

    private static void set(Object target, String name, long value) throws ReflectiveOperationException {
        Field field = target.getClass()
            .getDeclaredField(name);
        field.setAccessible(true);
        field.setLong(target, value);
    }
}

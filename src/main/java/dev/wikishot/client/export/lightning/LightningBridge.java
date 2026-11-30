package dev.wikishot.client.export.lightning;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

import com.google.gson.JsonObject;

/**
 * The reflective, optional link to the Lightning mod.
 *
 * <p>
 * Lightning owns the scene format: its own scanner decides what a cell is (including GregTech's MetaTileEntity id in
 * place of block metadata), and its own capture pipeline turns each cell into baked quads and textures. WikiShot only
 * supplies the world to read, so the two cannot drift apart. Nothing here is a compile-time dependency.
 * </p>
 */
public final class LightningBridge {

    private static final String SCAN_CLASS = "com.lightning.mod.core.scan.StructureScan";
    private static final String SAMPLER_INTERFACE = "com.lightning.mod.core.sampling.IBlockSampler";
    private static final String SAMPLER_CLASS = "com.lightning.mod.core.sampling.PolicyBackedBlockSampler";
    private static final String BAKE_CLASS = "com.lightning.mod.client.meshcapture.MeshCaptureService";
    private static final String ENVELOPE_CLASS = "com.lightning.mod.client.export.SceneEnvelopeBuilder";

    private static LightningBridge resolved;
    private static String unavailableReason;

    private final Constructor<?> sampler;
    private final Method scan;
    private final Method bake;
    private final Method envelope;

    private LightningBridge(Constructor<?> sampler, Method scan, Method bake, Method envelope) {
        this.sampler = sampler;
        this.scan = scan;
        this.bake = bake;
        this.envelope = envelope;
    }

    /** The bridge, or {@code null} when this client cannot write Lightning scenes; see {@link #unavailableReason()}. */
    public static synchronized LightningBridge resolve() {
        if (resolved != null || unavailableReason != null) return resolved;
        ClassLoader loader = LightningBridge.class.getClassLoader();
        Class<?> bakeClass;
        try {
            bakeClass = Class.forName(BAKE_CLASS, false, loader);
        } catch (ClassNotFoundException | LinkageError missing) {
            unavailableReason = "the Lightning mod is not installed";
            return null;
        }
        try {
            Method bakeMethod;
            try {
                bakeMethod = bakeClass.getMethod("finalizeStructureJson", JsonObject.class, World.class);
            } catch (NoSuchMethodException outdated) {
                unavailableReason = "this Lightning build cannot capture from a caller-supplied world "
                    + "(MeshCaptureService.finalizeStructureJson(JsonObject, World) is missing)";
                return null;
            }
            Class<?> samplerInterface = Class.forName(SAMPLER_INTERFACE, false, loader);
            Method scanMethod = Class.forName(SCAN_CLASS, false, loader)
                .getMethod(
                    "scanToStructureJson",
                    World.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    String.class,
                    samplerInterface,
                    EntityPlayerMP.class);
            Constructor<?> samplerConstructor = Class.forName(SAMPLER_CLASS, false, loader)
                .getConstructor();
            Method envelopeMethod = Class.forName(ENVELOPE_CLASS, false, loader)
                .getMethod("toEnvelope", JsonObject.class);
            resolved = new LightningBridge(samplerConstructor, scanMethod, bakeMethod, envelopeMethod);
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError incompatible) {
            unavailableReason = "this Lightning build is not compatible: " + incompatible;
        }
        return resolved;
    }

    /** Why {@link #resolve()} returned {@code null}; empty while the bridge is usable. */
    public static synchronized String unavailableReason() {
        return unavailableReason == null ? "" : unavailableReason;
    }

    /** Reads the box into Lightning's intermediate scan document. */
    JsonObject scan(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String structureId)
        throws Exception {
        return (JsonObject) invoke(
            scan,
            world,
            minX,
            minY,
            minZ,
            maxX,
            maxY,
            maxZ,
            structureId,
            sampler.newInstance(),
            null);
    }

    /** Turns a scan document into a finished scene, in place. Must run on the client render thread. */
    void bake(JsonObject scene, World world) throws Exception {
        invoke(bake, scene, world);
    }

    /** Wraps a finished scene in the compressed envelope the Wiki stores. */
    JsonObject envelope(JsonObject scene) throws Exception {
        return (JsonObject) invoke(envelope, scene);
    }

    private static Object invoke(Method method, Object... arguments) throws Exception {
        try {
            return method.invoke(null, arguments);
        } catch (InvocationTargetException wrapped) {
            Throwable cause = wrapped.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw wrapped;
        }
    }
}

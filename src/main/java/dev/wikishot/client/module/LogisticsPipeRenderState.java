package dev.wikishot.client.module;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraft.tileentity.TileEntity;

/**
 * LogisticsPipes pipe connections and textures, copied from the live pipe to the snapshot copy.
 *
 * <h2>Same shape as BuildCraft, and for the same reason</h2>
 *
 * <p>
 * {@code LogisticsTileGenericPipe} is built on BuildCraft's pipe contract, and it keeps the same kind of carrier:
 * {@code public final PipeRenderState renderState}, holding a connection matrix and a texture matrix, none of it
 * persisted. {@code computeConnections} is called from {@code updateEntity} and from {@code initialize}, and the
 * step that pushes the result into {@code renderState} is inlined in {@code updateEntity} behind the private
 * {@code refreshRenderState} flag. So unlike BuildCraft there is no protected entry point that rebuilds the state
 * without a tick, and unlike Applied Energistics there is no packet to replay: copying the live object is the only
 * route that does not involve WikiShot reimplementing the mod.
 * </p>
 *
 * <p>
 * The encoding is the mod's own. {@code PipeRenderState implements IClientState} with
 * {@code writeData(LPDataOutputStream)} / {@code readData(LPDataInputStream)}, which is what LogisticsPipes puts on
 * its own wire; both stream types are constructed reflectively because LogisticsPipes is an optional dependency and
 * nothing here may reference its classes at compile time.
 * </p>
 */
final class LogisticsPipeRenderState implements TransientRenderState {

    private static final String ID = "logisticspipes-pipe";

    private static volatile Access access;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean handles(TileEntity live) {
        Access resolved = resolve();
        return resolved.available && resolved.pipeTile.isInstance(live);
    }

    @Override
    public byte[] capture(TileEntity live) throws Exception {
        Access resolved = resolve();
        Object state = resolved.renderStateOf(live);
        if (state == null) return null;
        Object out = resolved.newOutputStream.newInstance();
        resolved.writeData.invoke(state, out);
        byte[] bytes = (byte[]) resolved.toByteArray.invoke(out);
        return bytes == null || bytes.length == 0 ? null : bytes;
    }

    @Override
    public void restore(TileEntity copy, byte[] state) throws Exception {
        Access resolved = resolve();
        Object target = resolved.renderStateOf(copy);
        if (target == null) return;
        Object in = resolved.newInputStream.newInstance(state);
        resolved.readData.invoke(target, in);
    }

    private static Access resolve() {
        Access resolved = access;
        if (resolved == null) {
            synchronized (LogisticsPipeRenderState.class) {
                resolved = access;
                if (resolved == null) {
                    resolved = Access.create();
                    access = resolved;
                }
            }
        }
        return resolved;
    }

    /** Resolved once per client session; a pack without LogisticsPipes leaves {@link #available} false. */
    private static final class Access {

        final boolean available;
        private final Class<?> pipeTile;
        private final Field renderState;
        private final Method writeData;
        private final Method readData;
        private final Constructor<?> newOutputStream;
        private final Constructor<?> newInputStream;
        private final Method toByteArray;

        private Access(boolean available, Class<?> pipeTile, Field renderState, Method writeData, Method readData,
            Constructor<?> newOutputStream, Constructor<?> newInputStream, Method toByteArray) {
            this.available = available;
            this.pipeTile = pipeTile;
            this.renderState = renderState;
            this.writeData = writeData;
            this.readData = readData;
            this.newOutputStream = newOutputStream;
            this.newInputStream = newInputStream;
            this.toByteArray = toByteArray;
        }

        static Access create() {
            try {
                Class<?> tile = Class.forName("logisticspipes.pipes.basic.LogisticsTileGenericPipe");
                Class<?> state = Class.forName("logisticspipes.renderer.state.PipeRenderState");
                Class<?> output = Class.forName("logisticspipes.network.LPDataOutputStream");
                Class<?> input = Class.forName("logisticspipes.network.LPDataInputStream");
                Field field = tile.getField("renderState");
                Method write = state.getMethod("writeData", output);
                Method read = state.getMethod("readData", input);
                Constructor<?> newOut = output.getConstructor();
                Constructor<?> newIn = input.getConstructor(byte[].class);
                Method bytes = output.getMethod("toByteArray");
                field.setAccessible(true);
                return new Access(true, tile, field, write, read, newOut, newIn, bytes);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
                return new Access(false, null, null, null, null, null, null, null);
            }
        }

        Object renderStateOf(TileEntity tile) throws ReflectiveOperationException {
            if (!available || !pipeTile.isInstance(tile)) return null;
            return renderState.get(tile);
        }
    }
}

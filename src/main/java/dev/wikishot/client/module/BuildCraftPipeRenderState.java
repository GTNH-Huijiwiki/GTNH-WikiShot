package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraft.tileentity.TileEntity;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * BuildCraft pipe connections, textures and wires, copied from the live pipe to the snapshot copy.
 *
 * <h2>Why a plain NBT copy draws a disconnected pipe</h2>
 *
 * <p>
 * {@code TileGenericPipe} keeps everything the renderer needs in {@code public final PipeRenderState renderState}:
 * a connection matrix, a texture matrix and a wire matrix. None of it is persisted. {@code computeConnections}
 * fills {@code pipeConnectionsBuffer} and {@code refreshRenderState} pushes that into the matrices, and both are
 * driven from {@code updateEntity} behind a {@code refreshRenderState} flag. WikiShot never ticks anything, so the
 * copy keeps the empty matrix its constructor gave it and every pipe draws as an isolated stub.
 * </p>
 *
 * <h2>Why the state is copied rather than recomputed</h2>
 *
 * <p>
 * BuildCraft is the one mod of the three where recomputing would also work: {@code computeConnections} and
 * {@code refreshRenderState} are {@code protected}, and {@code computeConnections} reads neighbours through
 * {@code getTile(ForgeDirection)}, which a snapshot world answers. It is not used, for one reason: it would give
 * BuildCraft pipes a different boundary rule from every other block in the picture. A recomputed pipe at the edge
 * of the selection would drop its connection to the world outside, while a copied one keeps the stub the player
 * actually sees. Which of those is wanted is a question about the picture, not about BuildCraft, so it belongs in
 * one place for all mods rather than being decided differently here.
 * </p>
 *
 * <p>
 * The bytes are BuildCraft's own: {@code PipeRenderState implements ISerializable} and the pair
 * {@code writeData(ByteBuf)} / {@code readData(ByteBuf)} is the same encoding the mod puts on the wire. WikiShot
 * neither reads nor understands them.
 * </p>
 */
final class BuildCraftPipeRenderState implements TransientRenderState {

    private static final String ID = "buildcraft-pipe";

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
        ByteBuf buffer = Unpooled.buffer();
        resolved.writeData.invoke(state, buffer);
        int length = buffer.readableBytes();
        if (length == 0) return null;
        byte[] bytes = new byte[length];
        buffer.readBytes(bytes);
        return bytes;
    }

    @Override
    public void restore(TileEntity copy, byte[] state) throws Exception {
        Access resolved = resolve();
        Object target = resolved.renderStateOf(copy);
        if (target == null) return;
        resolved.readData.invoke(target, Unpooled.wrappedBuffer(state));
    }

    private static Access resolve() {
        Access resolved = access;
        if (resolved == null) {
            synchronized (BuildCraftPipeRenderState.class) {
                resolved = access;
                if (resolved == null) {
                    resolved = Access.create();
                    access = resolved;
                }
            }
        }
        return resolved;
    }

    /** Resolved once per client session; a pack without BuildCraft leaves {@link #available} false. */
    private static final class Access {

        final boolean available;
        private final Class<?> pipeTile;
        private final Field renderState;
        private final Method writeData;
        private final Method readData;

        private Access(boolean available, Class<?> pipeTile, Field renderState, Method writeData, Method readData) {
            this.available = available;
            this.pipeTile = pipeTile;
            this.renderState = renderState;
            this.writeData = writeData;
            this.readData = readData;
        }

        static Access create() {
            try {
                Class<?> tile = Class.forName("buildcraft.transport.TileGenericPipe");
                Class<?> state = Class.forName("buildcraft.transport.PipeRenderState");
                Field field = tile.getField("renderState");
                Method write = state.getMethod("writeData", ByteBuf.class);
                Method read = state.getMethod("readData", ByteBuf.class);
                field.setAccessible(true);
                return new Access(true, tile, field, write, read);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
                return new Access(false, null, null, null, null);
            }
        }

        Object renderStateOf(TileEntity tile) throws ReflectiveOperationException {
            if (!available || !pipeTile.isInstance(tile)) return null;
            return renderState.get(tile);
        }
    }
}

package dev.wikishot.client.module;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Method;
import java.util.EnumSet;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * Applied Energistics cable connections and channel counts, copied from the live bus to the snapshot copy.
 *
 * <h2>Why this one cannot be rebuilt</h2>
 *
 * <p>
 * Every other WikiShot compatibility adapter calls a mod entry point that recomputes derived state from the blocks
 * that are present. There is no such entry point here, and the bytecode says why:
 * </p>
 *
 * <ul>
 * <li>{@code PartCable.connections} is a {@code private EnumSet<ForgeDirection>}. {@code PartCable} declares no NBT
 * methods at all, so nothing about it survives {@code writeToNBT}.</li>
 * <li>{@code PartCable.getBoxes} branches on {@code Platform.isServer()}. The server branch asks
 * {@code getGridNode().getConnectedSides()}; the client branch clears the set and only re-adds sides occupied by
 * parts on the <em>same</em> block. Cable-to-cable connections across blocks are never computed client side.</li>
 * <li>{@code AENetworkProxy.getNode()} creates a grid node only when {@code Platform.isServer()} is true, so a
 * client copy has no grid to ask in the first place.</li>
 * </ul>
 *
 * <p>
 * The client is a pure receiver: it learns its connections from {@code readFromStream} and nothing else. Which
 * means the only place the answer exists is the live tile the player is standing in front of.
 * </p>
 *
 * <h2>Why not compute it ourselves</h2>
 *
 * <p>
 * Six neighbour checks would look like a fix and would be wrong in ways that are hard to see in a screenshot: AE
 * cables of different colours deliberately do not connect, dense cables connect only to what can carry their
 * channels, P2P tunnels and quartz fibre have their own rules, and smart cables draw a channel count that a
 * geometric rule cannot know. Copying the set the game itself is rendering from keeps all of that correct without
 * WikiShot knowing any of it.
 * </p>
 *
 * <h2>Reach</h2>
 *
 * <p>
 * {@code TileCableBus} implements {@code AEMultiTile} and therefore {@code IPartHost}, whose
 * {@code getPart(ForgeDirection)} is public API; {@code ForgeDirection.UNKNOWN} is the centre part, which is the
 * cable. Only the two accessors are package-private, and they are resolved as methods rather than fields because a
 * method signature is the more stable of the two across a mod update.
 * </p>
 */
final class Ae2CableRenderState implements TransientRenderState {

    private static final String ID = "ae2-cable";
    private static final byte FORMAT = 1;
    /** Directions in a fixed order, so the stored bitmask does not depend on enum ordinals staying put. */
    private static final ForgeDirection[] SIDES = { ForgeDirection.DOWN, ForgeDirection.UP, ForgeDirection.NORTH,
        ForgeDirection.SOUTH, ForgeDirection.WEST, ForgeDirection.EAST };

    private static volatile Access access;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean handles(TileEntity live) {
        Access resolved = resolve();
        return resolved.available && resolved.partHost.isInstance(live);
    }

    @Override
    public byte[] capture(TileEntity live) throws Exception {
        Access resolved = resolve();
        Object cable = resolved.centreCable(live);
        if (cable == null) return null;

        @SuppressWarnings("unchecked")
        EnumSet<ForgeDirection> connections = (EnumSet<ForgeDirection>) resolved.getConnections.invoke(cable);
        int[] channels = (int[]) resolved.getChannelsOnSide.invoke(cable);
        // An unconnected cable is the state a plain NBT copy already produces, so there is nothing to carry and no
        // reason to grow the snapshot for it.
        if (connections == null || connections.isEmpty()) return null;

        int mask = 0;
        for (int index = 0; index < SIDES.length; index++) {
            if (connections.contains(SIDES[index])) mask |= 1 << index;
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream(16);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(FORMAT);
            out.writeByte(mask);
            int count = channels == null ? 0 : Math.min(channels.length, SIDES.length);
            out.writeByte(count);
            for (int index = 0; index < count; index++) out.writeByte(Math.max(0, Math.min(255, channels[index])));
        }
        return bytes.toByteArray();
    }

    @Override
    public void restore(TileEntity copy, byte[] state) throws Exception {
        Access resolved = resolve();
        Object cable = resolved.centreCable(copy);
        if (cable == null) return;

        int mask;
        int count;
        int[] channels;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(state))) {
            if (in.readByte() != FORMAT) return;
            mask = in.readUnsignedByte();
            count = in.readUnsignedByte();
            channels = new int[count];
            for (int index = 0; index < count; index++) channels[index] = in.readUnsignedByte();
        }

        EnumSet<ForgeDirection> connections = EnumSet.noneOf(ForgeDirection.class);
        for (int index = 0; index < SIDES.length; index++) {
            if ((mask & 1 << index) != 0) connections.add(SIDES[index]);
        }
        resolved.setConnections.invoke(cable, connections);

        // getChannelsOnSide hands back the live array, so the counts are written through it rather than through a
        // setter the mod does not have.
        int[] target = (int[]) resolved.getChannelsOnSide.invoke(cable);
        if (target == null) return;
        for (int index = 0; index < Math.min(count, target.length); index++) target[index] = channels[index];
    }

    private static Access resolve() {
        Access resolved = access;
        if (resolved == null) {
            synchronized (Ae2CableRenderState.class) {
                resolved = access;
                if (resolved == null) {
                    resolved = Access.create();
                    access = resolved;
                }
            }
        }
        return resolved;
    }

    /** Resolved once per client session; a missing mod leaves {@link #available} false and costs nothing after. */
    private static final class Access {

        final boolean available;
        private final Class<?> partHost;
        private final Class<?> partCable;
        private final Method getPart;
        private final Method getConnections;
        private final Method setConnections;
        private final Method getChannelsOnSide;

        private Access(boolean available, Class<?> partHost, Class<?> partCable, Method getPart, Method getConnections,
            Method setConnections, Method getChannelsOnSide) {
            this.available = available;
            this.partHost = partHost;
            this.partCable = partCable;
            this.getPart = getPart;
            this.getConnections = getConnections;
            this.setConnections = setConnections;
            this.getChannelsOnSide = getChannelsOnSide;
        }

        static Access create() {
            try {
                Class<?> host = Class.forName("appeng.api.parts.IPartHost");
                Class<?> cable = Class.forName("appeng.parts.networking.PartCable");
                Method part = host.getMethod("getPart", ForgeDirection.class);
                Method get = cable.getDeclaredMethod("getConnections");
                Method set = cable.getDeclaredMethod("setConnections", EnumSet.class);
                Method channels = cable.getDeclaredMethod("getChannelsOnSide");
                get.setAccessible(true);
                set.setAccessible(true);
                channels.setAccessible(true);
                return new Access(true, host, cable, part, get, set, channels);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
                return new Access(false, null, null, null, null, null, null);
            }
        }

        /** The centre part of a cable bus, or {@code null} when this host is a bus without a cable in it. */
        Object centreCable(TileEntity tile) throws ReflectiveOperationException {
            if (!available || !partHost.isInstance(tile)) return null;
            Object centre = getPart.invoke(tile, ForgeDirection.UNKNOWN);
            return partCable.isInstance(centre) ? centre : null;
        }
    }
}

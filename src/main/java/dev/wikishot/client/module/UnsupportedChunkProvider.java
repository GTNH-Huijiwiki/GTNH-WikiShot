package dev.wikishot.client.module;

import java.util.Collections;
import java.util.List;

import net.minecraft.entity.EnumCreatureType;
import net.minecraft.util.IProgressUpdate;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;

/**
 * Chunk provider for WikiShot's isolated worlds: direct chunk access is rejected rather than served.
 *
 * <p>
 * Both isolated worlds answer block, metadata, light and TileEntity queries from their own storage, so nothing
 * that behaves has a reason to reach for a {@link Chunk}. Something that does is either trying to mutate a world
 * it should not see or expecting live terrain that does not exist; a loud exception naming the caller is far more
 * useful than a fabricated empty chunk that silently renders as a hole.
 * </p>
 */
final class UnsupportedChunkProvider implements IChunkProvider {

    private final String owner;

    UnsupportedChunkProvider(String owner) {
        this.owner = owner;
    }

    @Override
    public boolean chunkExists(int x, int z) {
        return false;
    }

    @Override
    public Chunk provideChunk(int x, int z) {
        throw unsupported();
    }

    @Override
    public Chunk loadChunk(int x, int z) {
        throw unsupported();
    }

    @Override
    public void populate(IChunkProvider provider, int x, int z) {
        throw unsupported();
    }

    @Override
    public boolean saveChunks(boolean saveAll, IProgressUpdate progress) {
        return true;
    }

    @Override
    public boolean unloadQueuedChunks() {
        return false;
    }

    @Override
    public boolean canSave() {
        return false;
    }

    @Override
    public String makeString() {
        return owner;
    }

    @Override
    public List<BiomeGenBase.SpawnListEntry> getPossibleCreatures(EnumCreatureType type, int x, int y, int z) {
        return Collections.emptyList();
    }

    @Override
    public ChunkPosition func_147416_a(World world, String name, int x, int y, int z) {
        return null;
    }

    @Override
    public int getLoadedChunkCount() {
        return 0;
    }

    @Override
    public void recreateStructures(int x, int z) {}

    @Override
    public void saveExtraData() {}

    private UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException(
            "Direct Chunk access requested from " + owner + "; WikiShot only exposes its isolated World API");
    }
}

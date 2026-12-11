package dev.wikishot.client.module;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.init.Blocks;
import net.minecraft.util.IIcon;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import com.gtnewhorizon.gtnhlib.client.renderer.DirectTessellator;
import com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager;
import com.gtnewhorizon.gtnhlib.client.renderer.vbo.VertexBuffer;
import com.gtnewhorizon.gtnhlib.client.renderer.vertex.DefaultVertexFormat;
import com.gtnewhorizon.gtnhlib.client.renderer.vertex.VertexFormat;
import com.gtnewhorizons.angelica.mixins.interfaces.IPatchedTextureAtlasSprite;
import com.gtnewhorizons.angelica.mixins.interfaces.ITexturesCache;
import com.gtnewhorizons.angelica.utils.AnimationsRenderUtils;

import dev.wikishot.WikiShot;
import dev.wikishot.selection.BlockPosition;

/** Session-owned batches for the opaque preview pass. Positions retain native Y/Z/X submission order. */
final class PreviewBlockGeometry implements AutoCloseable {

    private static final int MIN_BATCH = 16;
    // Limit the transient capture in blocks, and retained GPU memory in actual bytes (including emissive overlays).
    private static final int MAX_BATCH_BLOCKS = 8_192;
    private static final int MAX_RETAINED_BLOCKS = 65_536;
    private static final int MAX_BATCHES = 128;
    private static final int MAX_VERTEX_BYTES = 48 * 1024 * 1024;
    private int retainedBytes;
    private final List<Batch> batches = new ArrayList<>();
    final List<BlockPosition> passOneCandidates = new ArrayList<>();
    private final RegionBlockAccess access;
    private final TextureUsage textures;

    PreviewBlockGeometry(BlockScene scene, RegionBlockAccess access) {
        this.access = access;
        textures = new TextureUsage(access);
        List<BlockPosition> positions = scene.previewPositions();
        // A modded neighbour or tile can change the light, tint or occlusion of a vanilla face between frames.
        // Submit the whole opaque pass as a single native draw in these scenes, still skipping empty space.
        if (!scene.tileEntities()
            .isEmpty() || hasForeignBlocks(scene, positions)) {
            add(positions, 0, positions.size(), false);
            passOneCandidates.addAll(positions);
            return;
        }
        Table<Block, Integer, Boolean> types = HashBasedTable.create();
        int liveStart = 0;
        int staticStart = 0;
        int retained = 0;
        int meshCount = 0;
        for (int i = 0; i <= positions.size(); i++) {
            if (i < positions.size()) {
                BlockPosition pos = positions.get(i);
                Block block = scene.block(pos.x, pos.y, pos.z);
                int meta = scene.metadata(pos.x, pos.y, pos.z);
                Boolean stable = types.get(block, meta);
                if (stable == null) {
                    stable = staticCube(block, meta);
                    types.put(block, meta, stable);
                }
                if (stable) continue;
                passOneCandidates.add(pos);
            }
            int available = Math.min(i - staticStart, MAX_RETAINED_BLOCKS - retained);
            while (available >= MIN_BATCH && meshCount < MAX_BATCHES) {
                int count = Math.min(available, MAX_BATCH_BLOCKS);
                add(positions, liveStart, staticStart, false);
                add(positions, staticStart, staticStart + count, true);
                staticStart += count;
                liveStart = staticStart;
                available -= count;
                retained += count;
                meshCount++;
            }
            staticStart = i + 1;
        }
        add(positions, liveStart, positions.size(), false);
    }

    private static boolean hasForeignBlocks(BlockScene scene, List<BlockPosition> positions) {
        for (BlockPosition pos : positions) {
            if (!scene.block(pos.x, pos.y, pos.z)
                .getClass()
                .getName()
                .startsWith("net.minecraft.block.")) return true;
        }
        return false;
    }

    private static boolean staticCube(Block block, int meta) {
        if (block.getRenderType() != 0 || block.getRenderBlockPass() != 0
            || !block.isOpaqueCube()
            || !block.renderAsNormalBlock()
            || block.hasTileEntity(meta)
            || block == Blocks.grass
            || block == Blocks.mycelium) return false;
        for (int side = 0; side < 6; side++) {
            IIcon icon = block.getIcon(side, meta);
            if (!(icon instanceof TextureAtlasSprite sprite) || sprite.hasAnimationMetadata()) return false;
        }
        return true;
    }

    private void add(List<BlockPosition> positions, int from, int to, boolean retain) {
        if (from < to) batches.add(new Batch(positions.subList(from, to), retain));
    }

    interface Draw {

        int render(List<BlockPosition> positions, RegionBlockAccess access);
    }

    int renderOpaque(Draw draw) {
        int count = 0;
        for (Batch batch : batches) count += batch.draw(draw);
        return count;
    }

    @Override
    public void close() {
        for (Batch batch : batches) batch.release();
        batches.clear();
        passOneCandidates.clear();
    }

    /** Angelica reports the actual sprites emitted by RenderBlocks, including resource-pack substitutions. */
    private static final class TextureUsage extends RegionBlockAccess implements ITexturesCache {

        final Set<IIcon> animated = new HashSet<>();

        TextureUsage(RegionBlockAccess access) {
            super(access);
        }

        @Override
        public Set<IIcon> getRenderedTextures() {
            return animated;
        }

        @Override
        public void enableTextureTracking() {}

        @Override
        public void track(IPatchedTextureAtlasSprite sprite) {
            if (sprite instanceof TextureAtlasSprite atlas && atlas.hasAnimationMetadata()) animated.add(atlas);
        }
    }

    private final class Batch {

        final List<BlockPosition> positions;
        boolean retain;
        TerrainMesh mesh;
        int rendered;

        Batch(List<BlockPosition> positions, boolean retain) {
            this.positions = positions;
            this.retain = retain;
        }

        int draw(Draw draw) {
            if (!retain || TessellatorManager.isCurrentlyCapturing() || TessellatorManager.getDirectCaptureDepth() != 0)
                return draw.render(positions, access);
            // Errors already pending belong to the live renderer. Never consume one as a cache miss.
            checkGl();
            if (mesh == null) capture(draw);
            if (mesh != null) {
                try {
                    mesh.draw();
                    return rendered;
                } catch (RuntimeException | LinkageError failure) {
                    disable(failure);
                }
            }
            return draw.render(positions, access);
        }

        private void capture(Draw draw) {
            DirectTessellator capture;
            VertexFormat format = DefaultVertexFormat.POSITION_TEXTURE_COLOR_LIGHT;
            try {
                capture = TessellatorManager.startCapturingDirect(format);
            } catch (RuntimeException | LinkageError failure) {
                disable(failure);
                return;
            }
            TerrainMesh acquired = null;
            try {
                try {
                    textures.animated.clear();
                    AnimationsRenderUtils.pushCache(textures);
                    try {
                        // A failing native block renderer must propagate to the GUI's normal error/retry handling.
                        rendered = draw.render(positions, textures);
                        checkGl();
                    } finally {
                        AnimationsRenderUtils.popCache();
                    }
                    if (textures.animated.isEmpty()) {
                        acquired = upload(capture, format);
                    } else {
                        retain = false;
                    }
                } finally {
                    TessellatorManager.stopCapturingDirect();
                }
                mesh = acquired;
                if (mesh != null) retainedBytes += mesh.bytes;
            } finally {
                if (acquired != null && mesh == null) acquired.close();
            }
        }

        private TerrainMesh upload(DirectTessellator capture, VertexFormat format) {
            VertexBuffer buffer = null;
            int array = 0;
            int bound = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            try {
                int bytes = Math.multiplyExact(capture.getVertexCount(), format.getVertexSize());
                if (bytes > MAX_VERTEX_BYTES - retainedBytes) {
                    retain = false;
                    return null;
                }
                ByteBuffer vertices = capture.getWriteBuffer()
                    .duplicate();
                vertices.position(0);
                vertices.limit(bytes);
                // GL_QUADS outside a display list follows Angelica's native diagonal, including per-corner AO.
                buffer = new VertexBuffer(format, GL11.GL_QUADS);
                buffer.upload(vertices);
                array = GL30.glGenVertexArrays();
                checkGl();
                if (array == 0) throw new IllegalStateException("Cannot allocate a preview vertex array");
                return new TerrainMesh(buffer, array, bytes);
            } catch (RuntimeException | LinkageError failure) {
                if (array != 0) GL30.glDeleteVertexArrays(array);
                if (buffer != null) buffer.close();
                disable(failure);
                return null;
            } finally {
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, bound);
            }
        }

        private void disable(Throwable failure) {
            retain = false;
            release();
            WikiShot.LOG.warn("Preview terrain buffer unavailable, reverting to native blocks", failure);
        }

        void release() {
            if (mesh != null) {
                retainedBytes -= mesh.bytes;
                mesh.close();
                mesh = null;
            }
        }
    }

    private static final class TerrainMesh implements AutoCloseable {

        final VertexBuffer vertices;
        final int array;
        final int bytes;

        TerrainMesh(VertexBuffer vertices, int array, int bytes) {
            this.vertices = vertices;
            this.array = array;
            this.bytes = bytes;
        }

        void draw() {
            int previousArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            int previousBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            try {
                // Angelica stores attribute pointers on the VAO, outside its client-attrib stack.
                GL30.glBindVertexArray(array);
                checkGl();
                GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
                checkGl();
                try {
                    try {
                        vertices.setupState();
                        vertices.draw();
                    } finally {
                        vertices.cleanupState();
                    }
                } finally {
                    GL11.glPopClientAttrib();
                }
            } finally {
                GL30.glBindVertexArray(previousArray);
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previousBuffer);
            }
            checkGl();
        }

        @Override
        public void close() {
            GL30.glDeleteVertexArrays(array);
            vertices.close();
        }
    }

    private static void checkGl() {
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR)
            throw new IllegalStateException("Preview terrain GL error 0x" + Integer.toHexString(error));
    }
}

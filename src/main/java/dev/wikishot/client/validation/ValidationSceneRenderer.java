package dev.wikishot.client.validation;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.init.Blocks;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

import dev.wikishot.WikiShot;

final class ValidationSceneRenderer {

    static final int WIDTH = 512;
    static final int HEIGHT = 512;

    private static final float CAMERA_PITCH = 30.0F;
    private static final double ORTHOGRAPHIC_HALF_SIZE = 2.65D;
    private static final int EXPECTED_BLOCK_COUNT = 5;

    private final Minecraft minecraft;
    private final PreviewBlockAccess blockAccess = new PreviewBlockAccess();
    private final List<PreviewBlockAccess.Entry> blocks = new ArrayList<>();

    ValidationSceneRenderer(Minecraft minecraft) {
        this.minecraft = minecraft;
        addBlock(0, 0, 0, Blocks.stone, 0);
        addBlock(1, 0, 0, Blocks.glass, 0);
        addBlock(0, 0, 1, Blocks.grass, 0);
        addBlock(1, 0, 1, Blocks.glowstone, 0);
        addBlock(0, 1, 0, Blocks.bookshelf, 0);
    }

    List<ViewResult> renderAll(File outputDirectory, String runId) throws IOException {
        if (blocks.size() != EXPECTED_BLOCK_COUNT) {
            throw new IllegalStateException("Validation scene expected 5 blocks, got " + blocks.size());
        }
        if (!outputDirectory.isDirectory() && !outputDirectory.mkdirs()) {
            throw new IOException("Cannot create output directory: " + outputDirectory.getAbsolutePath());
        }

        WikiShot.LOG.info("[validation:{}] Scene ready: size={}x{}, blocks={}", runId, WIDTH, HEIGHT, describeBlocks());

        List<ViewResult> results = new ArrayList<>();
        for (ValidationView view : ValidationView.values()) {
            results.add(renderView(outputDirectory, runId, view));
        }
        return results;
    }

    private ViewResult renderView(File outputDirectory, String runId, ValidationView view) throws IOException {
        long totalStarted = System.nanoTime();
        long renderNanos;
        long readbackNanos;
        long conversionNanos;
        ValidationImage validationImage;

        WikiShot.LOG.info(
            "[validation:{}][{}] START yaw={} pitch={} projection=orthographic",
            runId,
            view.fileName,
            view.yaw,
            CAMERA_PITCH);

        long prepareStarted = System.nanoTime();
        RenderStateGuard guard = new RenderStateGuard();
        Framebuffer framebuffer = null;
        boolean lightmapEnabled = false;
        int previousRenderPass = MinecraftForgeClient.getRenderPass();
        long prepareNanos;
        try {
            framebuffer = new Framebuffer(WIDTH, HEIGHT, true);
            framebuffer.setFramebufferColor(0.0F, 0.0F, 0.0F, 0.0F);
            framebuffer.bindFramebuffer(true);
            framebuffer.framebufferClear();
            framebuffer.bindFramebuffer(true);
            verifyFramebuffer(framebuffer, runId, view);
            prepareNanos = System.nanoTime() - prepareStarted;

            setupCamera(view);
            setupRenderState();
            minecraft.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
            minecraft.entityRenderer.enableLightmap(0.0D);
            lightmapEnabled = true;
            verifyTextureBindings(runId, view);

            long renderStarted = System.nanoTime();
            int[] renderedPerPass = renderBlocks(runId, view);
            int renderedBlockCount = renderedPerPass[0] + renderedPerPass[1];
            if (renderedBlockCount != EXPECTED_BLOCK_COUNT) {
                throw new IllegalStateException(
                    "Expected five rendered blocks, got " + renderedBlockCount
                        + " across passes "
                        + Arrays.toString(renderedPerPass));
            }
            verifyNoGlError(runId, view, "block-render");
            renderNanos = System.nanoTime() - renderStarted;

            long readbackStarted = System.nanoTime();
            ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
            guard.preparePixelReadback();
            GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
            verifyNoGlError(runId, view, "pixel-readback");
            readbackNanos = System.nanoTime() - readbackStarted;

            long conversionStarted = System.nanoTime();
            validationImage = ValidationImage.fromRgba(pixels, WIDTH, HEIGHT);
            conversionNanos = System.nanoTime() - conversionStarted;

            WikiShot.LOG.info(
                "[validation:{}][{}] GPU complete: fbo={}, texture={}, renderedPasses={}, visiblePixels={}, "
                    + "transparentPixels={}, distinctVisibleRgb={}, bounds=[{},{}]-[{},{}]",
                runId,
                view.fileName,
                framebuffer.framebufferObject,
                framebuffer.framebufferTexture,
                Arrays.toString(renderedPerPass),
                validationImage.visiblePixels,
                validationImage.transparentPixels,
                validationImage.distinctVisibleRgbColors,
                validationImage.minX,
                validationImage.minY,
                validationImage.maxX,
                validationImage.maxY);
        } finally {
            ForgeHooksClient.setRenderPass(previousRenderPass);
            if (lightmapEnabled) {
                minecraft.entityRenderer.disableLightmap(0.0D);
            }
            if (framebuffer != null) {
                framebuffer.deleteFramebuffer();
            }
            guard.close();
        }
        verifyNoGlError(runId, view, "state-restore");

        if (!validationImage.hasUsefulAlpha()) {
            throw new IOException(
                "Rendered image failed alpha validation: visible=" + validationImage.visiblePixels
                    + ", transparent="
                    + validationImage.transparentPixels);
        }
        if (!validationImage.hasUsefulTextureDiversity()) {
            throw new IOException(
                "Rendered image failed texture-diversity validation: distinctVisibleRgb="
                    + validationImage.distinctVisibleRgbColors
                    + " (minimum 16); likely a missing or incorrectly bound block atlas");
        }

        File output = new File(outputDirectory, "five-blocks-" + view.fileName + ".png");
        long pngStarted = System.nanoTime();
        if (!ImageIO.write(validationImage.image, "png", output)) {
            throw new IOException("No PNG writer is available");
        }
        if (!output.isFile() || output.length() == 0L) {
            throw new IOException("PNG writer produced an empty or missing file: " + output.getAbsolutePath());
        }
        BufferedImage verification = ImageIO.read(output);
        if (verification == null || verification.getWidth() != WIDTH || verification.getHeight() != HEIGHT) {
            throw new IOException("PNG verification failed for " + output.getAbsolutePath());
        }
        long pngNanos = System.nanoTime() - pngStarted;
        long totalNanos = System.nanoTime() - totalStarted;

        ViewResult result = new ViewResult(
            view,
            output,
            prepareNanos,
            renderNanos,
            readbackNanos,
            conversionNanos,
            pngNanos,
            totalNanos,
            validationImage.visiblePixels,
            validationImage.transparentPixels);
        WikiShot.LOG.info(
            "[validation:{}][{}] PASS output={} bytes={} timingsMs={{prepare={}, render={}, readback={}, "
                + "convert={}, png={}, total={}}}",
            runId,
            view.fileName,
            output.getAbsolutePath(),
            output.length(),
            millis(prepareNanos),
            millis(renderNanos),
            millis(readbackNanos),
            millis(conversionNanos),
            millis(pngNanos),
            millis(totalNanos));
        return result;
    }

    private int[] renderBlocks(String runId, ValidationView view) {
        RenderBlocks renderer = new RenderBlocks(blockAccess);
        renderer.renderAllFaces = false;
        int[] renderedPerPass = new int[2];

        for (int pass = 0; pass <= 1; pass++) {
            ForgeHooksClient.setRenderPass(pass);
            configurePass(pass);
            Tessellator tessellator = Tessellator.instance;
            boolean drawing = false;
            try {
                tessellator.startDrawingQuads();
                drawing = true;
                for (PreviewBlockAccess.Entry entry : blocks) {
                    if (!entry.block.canRenderInPass(pass)) continue;
                    try {
                        if (renderer.renderBlockByRenderType(entry.block, entry.x, entry.y, entry.z)) {
                            renderedPerPass[pass]++;
                        } else {
                            WikiShot.LOG.warn(
                                "[validation:{}][{}] Renderer returned false: block={}, meta={}, pos=({},{},{}), "
                                    + "renderType={}, pass={}",
                                runId,
                                view.fileName,
                                Block.blockRegistry.getNameForObject(entry.block),
                                entry.metadata,
                                entry.x,
                                entry.y,
                                entry.z,
                                entry.block.getRenderType(),
                                pass);
                        }
                    } catch (RuntimeException exception) {
                        WikiShot.LOG.error(
                            "[validation:{}][{}] Renderer threw: block={}, class={}, meta={}, pos=({},{},{}), "
                                + "renderType={}, pass={}",
                            runId,
                            view.fileName,
                            Block.blockRegistry.getNameForObject(entry.block),
                            entry.block.getClass()
                                .getName(),
                            entry.metadata,
                            entry.x,
                            entry.y,
                            entry.z,
                            entry.block.getRenderType(),
                            pass,
                            exception);
                        throw exception;
                    }
                }
                tessellator.draw();
                drawing = false;
            } catch (RuntimeException exception) {
                WikiShot.LOG.error(
                    "[validation:{}][{}] Block render failed in pass {}; attempting Tessellator cleanup",
                    runId,
                    view.fileName,
                    pass,
                    exception);
                throw exception;
            } finally {
                if (drawing) {
                    try {
                        tessellator.draw();
                    } catch (RuntimeException cleanupFailure) {
                        WikiShot.LOG.error(
                            "[validation:{}][{}] Tessellator cleanup failed in pass {}",
                            runId,
                            view.fileName,
                            pass,
                            cleanupFailure);
                    }
                }
            }
        }
        return renderedPerPass;
    }

    private static void setupRenderState() {
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glViewport(0, 0, WIDTH, HEIGHT);
        GL11.glColorMask(true, true, true, true);
        GL11.glClearColor(0.0F, 0.0F, 0.0F, 0.0F);
        GL11.glClearDepth(1.0D);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_BACK);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glShadeModel(GL11.GL_SMOOTH);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderHelper.disableStandardItemLighting();
    }

    private void verifyTextureBindings(String runId, ValidationView view) {
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        int atlasBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int expectedAtlas = minecraft.getTextureManager()
            .getTexture(TextureMap.locationBlocksTexture)
            .getGlTextureId();
        OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        int lightmapBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);

        WikiShot.LOG.info(
            "[validation:{}][{}] Texture bindings: active=0x{}, blockAtlas={{actual={}, expected={}}}, lightmap={}",
            runId,
            view.fileName,
            Integer.toHexString(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)),
            atlasBinding,
            expectedAtlas,
            lightmapBinding);
        if (expectedAtlas == 0 || atlasBinding != expectedAtlas) {
            throw new IllegalStateException(
                "Block atlas binding mismatch: expected=" + expectedAtlas + ", actual=" + atlasBinding);
        }
        if (lightmapBinding == 0) {
            throw new IllegalStateException("Lightmap texture is not bound");
        }
    }

    private static void configurePass(int pass) {
        if (pass == 0) {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
        } else {
            GL11.glEnable(GL11.GL_BLEND);
            OpenGlHelper
                .glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDepthMask(false);
        }
    }

    private static void setupCamera(ValidationView view) {
        double aspect = (double) WIDTH / (double) HEIGHT;
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(
            -ORTHOGRAPHIC_HALF_SIZE * aspect,
            ORTHOGRAPHIC_HALF_SIZE * aspect,
            -ORTHOGRAPHIC_HALF_SIZE,
            ORTHOGRAPHIC_HALF_SIZE,
            0.1D,
            100.0D);

        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glTranslated(0.0D, 0.0D, -12.0D);
        GL11.glRotatef(CAMERA_PITCH, 1.0F, 0.0F, 0.0F);
        GL11.glRotatef(view.yaw, 0.0F, 1.0F, 0.0F);
        GL11.glTranslated(-0.75D, -0.65D, -0.75D);
    }

    private static void verifyFramebuffer(Framebuffer framebuffer, String runId, ValidationView view) {
        int boundDrawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int status = OpenGlHelper.func_153167_i(OpenGlHelper.field_153198_e);
        WikiShot.LOG.info(
            "[validation:{}][{}] FBO check: expected={}, boundDraw={}, status=0x{}",
            runId,
            view.fileName,
            framebuffer.framebufferObject,
            boundDrawFramebuffer,
            Integer.toHexString(status));
        if (boundDrawFramebuffer != framebuffer.framebufferObject) {
            throw new IllegalStateException(
                "Unexpected draw framebuffer: expected=" + framebuffer.framebufferObject
                    + ", actual="
                    + boundDrawFramebuffer);
        }
        if (status != OpenGlHelper.field_153202_i) {
            throw new IllegalStateException("Framebuffer is incomplete: 0x" + Integer.toHexString(status));
        }
    }

    private static void verifyNoGlError(String runId, ValidationView view, String stage) {
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) {
            WikiShot.LOG.error(
                "[validation:{}][{}] OpenGL error after {}: 0x{}",
                runId,
                view.fileName,
                stage,
                Integer.toHexString(error));
            throw new IllegalStateException("OpenGL error after " + stage + ": 0x" + Integer.toHexString(error));
        }
    }

    private void addBlock(int x, int y, int z, Block block, int metadata) {
        PreviewBlockAccess.Entry entry = new PreviewBlockAccess.Entry(x, y, z, block, metadata);
        blocks.add(entry);
        blockAccess.put(entry);
    }

    private String describeBlocks() {
        List<String> descriptions = new ArrayList<>();
        for (PreviewBlockAccess.Entry entry : blocks) {
            descriptions.add(
                Block.blockRegistry.getNameForObject(
                    entry.block) + "@(" + entry.x + ',' + entry.y + ',' + entry.z + "):" + entry.metadata);
        }
        return descriptions.toString();
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1_000_000.0D);
    }

    static final class ViewResult {

        final ValidationView view;
        final File output;
        final long prepareNanos;
        final long renderNanos;
        final long readbackNanos;
        final long conversionNanos;
        final long pngNanos;
        final long totalNanos;
        final int visiblePixels;
        final int transparentPixels;

        ViewResult(ValidationView view, File output, long prepareNanos, long renderNanos, long readbackNanos,
            long conversionNanos, long pngNanos, long totalNanos, int visiblePixels, int transparentPixels) {
            this.view = view;
            this.output = output;
            this.prepareNanos = prepareNanos;
            this.renderNanos = renderNanos;
            this.readbackNanos = readbackNanos;
            this.conversionNanos = conversionNanos;
            this.pngNanos = pngNanos;
            this.totalNanos = totalNanos;
            this.visiblePixels = visiblePixels;
            this.transparentPixels = transparentPixels;
        }
    }
}

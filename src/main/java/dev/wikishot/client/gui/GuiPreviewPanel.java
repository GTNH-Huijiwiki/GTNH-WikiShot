package dev.wikishot.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.resources.I18n;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import dev.wikishot.client.render.PreviewRenderTarget;

/** Composites the persistent preview texture into the GUI without reading it back to the CPU. */
final class GuiPreviewPanel {

    private static final int CHECKER_SIZE = 8;
    private final Minecraft minecraft;
    private int left;
    private int top;
    private int right;
    private int bottom;

    GuiPreviewPanel(Minecraft minecraft) {
        this.minecraft = minecraft;
    }

    void setBounds(int left, int top, int right, int bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    void draw(GuiPreviewController controller) {
        switch (controller.state()) {
            case IDLE -> drawCentered(I18n.format("gui.wikishot.preview_no_selection"), 0xA0A0A0);
            case PENDING -> {
                if (controller.target()
                    .isValid()) drawReady(controller);
                else drawCentered(I18n.format("gui.wikishot.preview_loading"), 0xE0E0E0);
            }
            case ERROR -> drawError(controller.errorSummary());
            case READY -> drawReady(controller);
            case CLOSED -> drawCentered(I18n.format("gui.wikishot.preview_closed"), 0x808080);
        }
    }

    double horizontalPanFraction(int pixels, GuiPreviewController controller) {
        return pixels / (double) imageDimensions(controller)[0];
    }

    double verticalPanFraction(int pixels, GuiPreviewController controller) {
        return pixels / (double) imageDimensions(controller)[1];
    }

    private void drawReady(GuiPreviewController controller) {
        PreviewRenderTarget target = controller.target();
        if (!target.isValid()) {
            drawCentered(I18n.format("gui.wikishot.preview_unavailable"), 0xFF8080);
            return;
        }
        int availableHeight = Math.max(1, bottom - top - 34);
        int[] imageDimensions = imageDimensions(controller);
        int imageWidth = imageDimensions[0];
        int imageHeight = imageDimensions[1];
        int imageLeft = left + (right - left - imageWidth) / 2;
        int imageTop = top + 8 + (availableHeight - imageHeight) / 2;
        if (controller.transparent()) drawCheckerboard(imageLeft, imageTop, imageWidth, imageHeight);
        drawTexture(target, imageLeft, imageTop, imageWidth, imageHeight);

        String renderer = shortClassName(controller.rendererName());
        String details = I18n.format(
            "gui.wikishot.preview_details",
            target.width(),
            target.height(),
            String.format(java.util.Locale.ROOT, "%.1f", controller.renderMilliseconds()),
            renderer);
        FontRenderer font = minecraft.fontRenderer;
        String clipped = font.trimStringToWidth(details, right - left - 16);
        font.drawString(clipped, left + 8, bottom - 14, 0x9FAFC0);
    }

    private int[] imageDimensions(GuiPreviewController controller) {
        int availableWidth = Math.max(1, right - left - 16);
        int availableHeight = Math.max(1, bottom - top - 34);
        PreviewRenderTarget target = controller.target();
        if (!target.isValid()) return new int[] { availableWidth, availableHeight };
        double aspect = (double) target.width() / (double) target.height();
        int imageWidth = availableWidth;
        int imageHeight = Math.max(1, (int) Math.round(imageWidth / aspect));
        if (imageHeight > availableHeight) {
            imageHeight = availableHeight;
            imageWidth = Math.max(1, (int) Math.round(imageHeight * aspect));
        }
        return new int[] { imageWidth, imageHeight };
    }

    private void drawError(String error) {
        FontRenderer font = minecraft.fontRenderer;
        String heading = I18n.format("gui.wikishot.preview_error");
        int textWidth = right - left - 24;
        font.drawStringWithShadow(heading, left + 12, top + 28, 0xFF8080);
        font.drawSplitString(error, left + 12, top + 46, textWidth, 0xD0D0D0);
    }

    private void drawCentered(String text, int color) {
        FontRenderer font = minecraft.fontRenderer;
        int x = left + (right - left - font.getStringWidth(text)) / 2;
        int y = top + (bottom - top) / 2;
        font.drawString(text, x, y, color);
    }

    private static void drawCheckerboard(int left, int top, int width, int height) {
        for (int y = 0; y < height; y += CHECKER_SIZE) {
            for (int x = 0; x < width; x += CHECKER_SIZE) {
                boolean light = ((x / CHECKER_SIZE) + (y / CHECKER_SIZE)) % 2 == 0;
                Gui.drawRect(
                    left + x,
                    top + y,
                    left + Math.min(width, x + CHECKER_SIZE),
                    top + Math.min(height, y + CHECKER_SIZE),
                    light ? 0xFFB8B8B8 : 0xFF858585);
            }
        }
    }

    private static void drawTexture(PreviewRenderTarget target, int left, int top, int width, int height) {
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            OpenGlHelper
                .glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, target.textureId());
            double maximumU = (double) target.width() / (double) target.textureWidth();
            double maximumV = (double) target.height() / (double) target.textureHeight();
            Tessellator tessellator = Tessellator.instance;
            tessellator.startDrawingQuads();
            tessellator.addVertexWithUV(left, top + height, 0.0D, 0.0D, 0.0D);
            tessellator.addVertexWithUV(left + width, top + height, 0.0D, maximumU, 0.0D);
            tessellator.addVertexWithUV(left + width, top, 0.0D, maximumU, maximumV);
            tessellator.addVertexWithUV(left, top, 0.0D, 0.0D, maximumV);
            tessellator.draw();
        } finally {
            GL11.glPopAttrib();
            OpenGlHelper.setActiveTexture(activeTexture);
        }
    }

    private static String shortClassName(String name) {
        int delimiter = name.lastIndexOf('.');
        return delimiter >= 0 ? name.substring(delimiter + 1) : name;
    }
}

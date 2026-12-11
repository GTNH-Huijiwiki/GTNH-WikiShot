package dev.wikishot.client.render;

import net.minecraft.client.renderer.OpenGlHelper;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;

public final class RenderStateGuard implements AutoCloseable {

    private static final int CLIENT_ALL_ATTRIB_BITS = -1;
    private final int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int vertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int elementArrayBuffer = GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
    private final int pixelPackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
    private final int packAlignment = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
    private final int packRowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
    private final int packSkipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
    private final int packSkipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
    final boolean openGlEs = GL11.glGetString(GL11.GL_VERSION)
        .startsWith("OpenGL ES");
    private final boolean packSwapBytes = !openGlEs && GL11.glGetBoolean(GL11.GL_PACK_SWAP_BYTES);
    private final boolean rasterizerDiscard = GL11.glIsEnabled(GL30.GL_RASTERIZER_DISCARD);
    private final boolean framebufferSrgb = !openGlEs && GL11.glIsEnabled(GL30.GL_FRAMEBUFFER_SRGB);
    private final int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
    private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final float brightnessX = OpenGlHelper.lastBrightnessX;
    private final float brightnessY = OpenGlHelper.lastBrightnessY;
    private int renderbuffer;
    private int pixelUnpackBuffer;
    private boolean framebufferPrepared;
    private boolean closed;

    public RenderStateGuard() {
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushClientAttrib(CLIENT_ALL_ATTRIB_BITS);
        pushMatrix(GL11.GL_PROJECTION);
        pushMatrix(GL11.GL_MODELVIEW);
        pushTextureMatrix(OpenGlHelper.defaultTexUnit);
        pushTextureMatrix(OpenGlHelper.lightmapTexUnit);
        OpenGlHelper.setActiveTexture(activeTexture);
        GL11.glMatrixMode(matrixMode);
    }

    /** Vanilla allocates its colour texture from a null client pointer and binds a depth renderbuffer. */
    void prepareFramebuffer() {
        if (!framebufferPrepared) {
            renderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
            pixelUnpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
            framebufferPrepared = true;
        }
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
    }

    void preparePixelReadback() {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        if (!openGlEs) GL11.glPixelStorei(GL11.GL_PACK_SWAP_BYTES, GL11.GL_FALSE);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        popTextureMatrix(OpenGlHelper.lightmapTexUnit);
        popTextureMatrix(OpenGlHelper.defaultTexUnit);
        popMatrix(GL11.GL_MODELVIEW);
        popMatrix(GL11.GL_PROJECTION);
        GL11.glMatrixMode(matrixMode);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
        GL30.glBindVertexArray(vertexArray);
        GL11.glPopClientAttrib();
        GL11.glPopAttrib();
        if (framebufferPrepared) {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, pixelUnpackBuffer);
        }
        // Angelica's attribute stacks do not cover these pixel-store and modern rasterization states.
        restoreEnable(GL30.GL_RASTERIZER_DISCARD, rasterizerDiscard);
        if (!openGlEs) {
            GL11.glPixelStorei(GL11.GL_PACK_SWAP_BYTES, packSwapBytes ? GL11.GL_TRUE : GL11.GL_FALSE);
            restoreEnable(GL30.GL_FRAMEBUFFER_SRGB, framebufferSrgb);
        }
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, packAlignment);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, packRowLength);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, packSkipRows);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, packSkipPixels);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pixelPackBuffer);
        GL30.glBindVertexArray(vertexArray);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, elementArrayBuffer);
        GL20.glUseProgram(program);
        OpenGlHelper.setActiveTexture(activeTexture);
        OpenGlHelper.lastBrightnessX = brightnessX;
        OpenGlHelper.lastBrightnessY = brightnessY;
    }

    private static void restoreEnable(int capability, boolean enabled) {
        if (enabled) GL11.glEnable(capability);
        else GL11.glDisable(capability);
    }

    private static void pushMatrix(int mode) {
        GL11.glMatrixMode(mode);
        GL11.glPushMatrix();
    }

    private static void popMatrix(int mode) {
        GL11.glMatrixMode(mode);
        GL11.glPopMatrix();
    }

    private static void pushTextureMatrix(int unit) {
        OpenGlHelper.setActiveTexture(unit);
        pushMatrix(GL11.GL_TEXTURE);
    }

    private static void popTextureMatrix(int unit) {
        OpenGlHelper.setActiveTexture(unit);
        popMatrix(GL11.GL_TEXTURE);
    }
}

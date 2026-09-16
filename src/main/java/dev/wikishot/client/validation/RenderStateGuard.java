package dev.wikishot.client.validation;

import net.minecraft.client.renderer.OpenGlHelper;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;

final class RenderStateGuard implements AutoCloseable {

    private static final int CLIENT_ALL_ATTRIB_BITS = -1;

    private final int drawFramebuffer;
    private final int readFramebuffer;
    private final int program;
    private final int vertexArray;
    private final int arrayBuffer;
    private final int elementArrayBuffer;
    private final int pixelPackBuffer;
    private final int packAlignment;
    private final int packRowLength;
    private final int packSkipRows;
    private final int packSkipPixels;
    private final int matrixMode;
    private final int activeTexture;
    private final float brightnessX;
    private final float brightnessY;

    private boolean closed;

    RenderStateGuard() {
        drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        vertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        elementArrayBuffer = GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
        pixelPackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        packAlignment = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        packRowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
        packSkipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
        packSkipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
        matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        brightnessX = OpenGlHelper.lastBrightnessX;
        brightnessY = OpenGlHelper.lastBrightnessY;

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushClientAttrib(CLIENT_ALL_ATTRIB_BITS);
        pushMatrix(GL11.GL_PROJECTION);
        pushMatrix(GL11.GL_MODELVIEW);
        pushTextureMatrix(OpenGlHelper.defaultTexUnit);
        pushTextureMatrix(OpenGlHelper.lightmapTexUnit);
        OpenGlHelper.setActiveTexture(activeTexture);
        GL11.glMatrixMode(matrixMode);
    }

    void preparePixelReadback() {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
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

        GL11.glPopClientAttrib();
        GL11.glPopAttrib();

        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, packAlignment);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, packRowLength);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, packSkipRows);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, packSkipPixels);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pixelPackBuffer);
        GL30.glBindVertexArray(vertexArray);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, elementArrayBuffer);
        GL20.glUseProgram(program);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
        OpenGlHelper.setActiveTexture(activeTexture);

        OpenGlHelper.lastBrightnessX = brightnessX;
        OpenGlHelper.lastBrightnessY = brightnessY;
    }

    private static void pushMatrix(int mode) {
        GL11.glMatrixMode(mode);
        GL11.glPushMatrix();
    }

    private static void popMatrix(int mode) {
        GL11.glMatrixMode(mode);
        GL11.glPopMatrix();
    }

    private static void pushTextureMatrix(int textureUnit) {
        OpenGlHelper.setActiveTexture(textureUnit);
        pushMatrix(GL11.GL_TEXTURE);
    }

    private static void popTextureMatrix(int textureUnit) {
        OpenGlHelper.setActiveTexture(textureUnit);
        popMatrix(GL11.GL_TEXTURE);
    }
}

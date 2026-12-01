package dev.wikishot.client.render;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.commons.io.IOUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GLContext;

/** An export-owned color target. The enclosing RenderStateGuard restores the game's drawing state. */
final class SupersampleResolve implements AutoCloseable {

    private static final String VERTEX_SHADER = "#version 130\nvoid main() {"
        + "gl_Position = vec4(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0, 0.0, 1.0); }";
    private int program;
    private int sourceUniform;
    private int heightUniform;
    private int framebuffer;
    private int colorBuffer;
    private int vertexArray;
    private int width;
    private int height;

    void draw(int sourceTexture, int outputWidth, int outputHeight) throws IOException {
        if (program == 0) initialize();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        if (width != outputWidth || height != outputHeight) resize(outputWidth, outputHeight);
        GL11.glViewport(0, 0, outputWidth, outputHeight);
        GL11.glColorMask(true, true, true, true);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_DITHER);
        GL11.glDisable(GL11.GL_COLOR_LOGIC_OP);
        GL11.glDisable(GL11.GL_POLYGON_STIPPLE);
        GL11.glDisable(GL13.GL_MULTISAMPLE);
        GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
        GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB);
        int clipPlanes = GL11.glGetInteger(GL30.GL_MAX_CLIP_DISTANCES);
        for (int i = 0; i < clipPlanes; i++) GL11.glDisable(GL30.GL_CLIP_DISTANCE0 + i);

        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        boolean hasSamplers = GLContext.getCapabilities().OpenGL33
            || GLContext.getCapabilities().GL_ARB_sampler_objects;
        int sampler = hasSamplers ? GL11.glGetInteger(GL33.GL_SAMPLER_BINDING) : 0;
        try {
            if (sampler != 0) GL33.glBindSampler(0, 0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sourceTexture);
            GL20.glUseProgram(program);
            GL20.glUniform1i(sourceUniform, 0);
            GL20.glUniform1i(heightUniform, outputHeight);
            GL30.glBindVertexArray(vertexArray);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        } finally {
            if (sampler != 0) GL33.glBindSampler(0, sampler);
        }
    }

    private void initialize() throws IOException {
        String fragmentSource;
        try (InputStream input = SupersampleResolve.class
            .getResourceAsStream("/assets/wikishot/shaders/downsample2x.frag")) {
            if (input == null) throw new IOException("Missing downsample shader");
            fragmentSource = IOUtils.toString(input, StandardCharsets.UTF_8);
        }
        program = GL20.glCreateProgram();
        if (program == 0) throw new IllegalStateException("Cannot create downsample program");
        attach(GL20.GL_VERTEX_SHADER, VERTEX_SHADER);
        attach(GL20.GL_FRAGMENT_SHADER, fragmentSource);
        GL30.glBindFragDataLocation(program, 0, "color");
        GL20.glLinkProgram(program);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) throw new IllegalStateException(
            "Cannot link downsample program: " + GL20.glGetProgramInfoLog(program, 2048));
        sourceUniform = GL20.glGetUniformLocation(program, "source");
        heightUniform = GL20.glGetUniformLocation(program, "outputHeight");
        framebuffer = GL30.glGenFramebuffers();
        colorBuffer = GL30.glGenRenderbuffers();
        vertexArray = GL30.glGenVertexArrays();
        if (framebuffer == 0 || colorBuffer == 0 || vertexArray == 0)
            throw new IllegalStateException("Cannot allocate downsample target");
    }

    private void attach(int type, String source) {
        int shader = GL20.glCreateShader(type);
        if (shader == 0) throw new IllegalStateException("Cannot allocate downsample shader");
        try {
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) throw new IllegalStateException(
                "Cannot compile downsample shader: " + GL20.glGetShaderInfoLog(shader, 2048));
            GL20.glAttachShader(program, shader);
        } finally {
            GL20.glDeleteShader(shader);
        }
    }

    private void resize(int newWidth, int newHeight) {
        int previous = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        try {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, colorBuffer);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, newWidth, newHeight);
            GL30.glFramebufferRenderbuffer(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_COLOR_ATTACHMENT0,
                GL30.GL_RENDERBUFFER,
                colorBuffer);
            if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Incomplete downsample framebuffer");
            width = newWidth;
            height = newHeight;
        } finally {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, previous);
        }
    }

    @Override
    public void close() {
        if (vertexArray != 0) GL30.glDeleteVertexArrays(vertexArray);
        if (framebuffer != 0) GL30.glDeleteFramebuffers(framebuffer);
        if (colorBuffer != 0) GL30.glDeleteRenderbuffers(colorBuffer);
        if (program != 0) GL20.glDeleteProgram(program);
        vertexArray = framebuffer = colorBuffer = program = 0;
        width = height = 0;
    }
}

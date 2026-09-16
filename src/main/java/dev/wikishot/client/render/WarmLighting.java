package dev.wikishot.client.render;

import java.nio.FloatBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Applies WikiShot's warm-neutral white balance to vanilla fixed-function portrait lighting. */
public final class WarmLighting {

    public static final int WARMTH_SHIFT_KELVIN = 1800;
    private static final float GREEN_GAIN = 0.895F;
    private static final float BLUE_GAIN = 0.810F;

    private WarmLighting() {}

    /**
     * Warms the standard item lights by roughly 1800 K in photographic temperature-slider terms. Call this
     * immediately after {@code RenderHelper.enableStandardItemLighting()}.
     */
    public static void applyDefaultWhiteBalance() {
        GL11.glLight(GL11.GL_LIGHT0, GL11.GL_DIFFUSE, color(0.6F, 0.6F * GREEN_GAIN, 0.6F * BLUE_GAIN, 1.0F));
        GL11.glLight(GL11.GL_LIGHT1, GL11.GL_DIFFUSE, color(0.6F, 0.6F * GREEN_GAIN, 0.6F * BLUE_GAIN, 1.0F));
        GL11.glLightModel(GL11.GL_LIGHT_MODEL_AMBIENT, color(0.4F, 0.4F * GREEN_GAIN, 0.4F * BLUE_GAIN, 1.0F));
    }

    private static FloatBuffer color(float red, float green, float blue, float alpha) {
        FloatBuffer buffer = BufferUtils.createFloatBuffer(4);
        buffer.put(red)
            .put(green)
            .put(blue)
            .put(alpha);
        buffer.flip();
        return buffer;
    }
}

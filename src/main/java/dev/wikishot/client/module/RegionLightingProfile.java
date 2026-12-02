package dev.wikishot.client.module;

/** Immutable region-lighting preset. Custom presets own a deterministic 16x16 lightmap instead of player gamma. */
final class RegionLightingProfile {

    private static final int STUDIO_SKY_LIGHT = 15;

    static final RegionLightingProfile WORLD = new RegionLightingProfile(
        "world",
        "gui.wikishot.region.lighting.world",
        true,
        false,
        0.0F,
        0.0F,
        0.0F,
        1.0F,
        1.0F,
        1.0F);
    static final RegionLightingProfile BRIGHT_STUDIO = new RegionLightingProfile(
        "bright-studio",
        "gui.wikishot.region.lighting.bright_studio",
        false,
        true,
        0.94F,
        0.55F,
        0.06F,
        1.00F,
        0.99F,
        0.97F);
    static final RegionLightingProfile SOFT_DAYLIGHT = new RegionLightingProfile(
        "soft-daylight",
        "gui.wikishot.region.lighting.soft_daylight",
        false,
        true,
        0.82F,
        0.50F,
        0.03F,
        1.00F,
        0.99F,
        0.97F);
    static final RegionLightingProfile LOW_EXPOSURE = new RegionLightingProfile(
        "low-exposure",
        "gui.wikishot.region.lighting.low_exposure",
        false,
        true,
        0.65F,
        0.45F,
        0.00F,
        1.00F,
        0.99F,
        0.97F);
    static final RegionLightingProfile HIGH_CONTRAST = new RegionLightingProfile(
        "high-contrast",
        "gui.wikishot.region.lighting.high_contrast",
        false,
        true,
        0.90F,
        0.50F,
        0.00F,
        1.00F,
        0.98F,
        0.95F);

    private static final RegionLightingProfile[] ORDER = { BRIGHT_STUDIO, SOFT_DAYLIGHT, LOW_EXPOSURE, HIGH_CONTRAST,
        WORLD };

    final String id;
    final String translationKey;
    final boolean nativeLightmap;
    final boolean forceSmoothAmbientOcclusion;
    final float skyLevel;
    final float blockLevel;
    final float fillLight;
    private final float skyRed;
    private final float skyGreen;
    private final float skyBlue;

    private RegionLightingProfile(String id, String translationKey, boolean nativeLightmap,
        boolean forceSmoothAmbientOcclusion, float skyLevel, float blockLevel, float fillLight, float skyRed,
        float skyGreen, float skyBlue) {
        this.id = id;
        this.translationKey = translationKey;
        this.nativeLightmap = nativeLightmap;
        this.forceSmoothAmbientOcclusion = forceSmoothAmbientOcclusion;
        this.skyLevel = skyLevel;
        this.blockLevel = blockLevel;
        this.fillLight = fillLight;
        this.skyRed = skyRed;
        this.skyGreen = skyGreen;
        this.skyBlue = skyBlue;
    }

    RegionLightingProfile next() {
        for (int index = 0; index < ORDER.length; index++) {
            if (ORDER[index] == this) return ORDER[(index + 1) % ORDER.length];
        }
        return BRIGHT_STUDIO;
    }

    int applyPackedBrightness(int packedBrightness, int minimumBlockLight) {
        int sky = nativeLightmap ? packedBrightness >> 20 & 15 : STUDIO_SKY_LIGHT;
        int block = Math.max(packedBrightness >> 4 & 15, clampLight(minimumBlockLight));
        return sky << 20 | block << 4;
    }

    int applyScalarBrightness(int level) {
        return nativeLightmap ? level : STUDIO_SKY_LIGHT;
    }

    int lightmapColor(int skyLight, int blockLight) {
        // Studio profiles are environment light, not world skylight. Some third-party TESRs reset or omit their
        // lightmap UV and therefore sample row zero even after WikiShot supplied a full-sky packed brightness.
        // Keeping the studio sky component on every row makes the custom lightmap renderer-agnostic; the block
        // light axis remains variable for emissive content. Native world lighting never uses this texture.
        float sky = skyLevel;
        float block = blockLevel * vanillaBrightness(blockLight);
        int red = channel(screen(sky * skyRed, block));
        int green = channel(screen(sky * skyGreen, block * 0.72F));
        int blue = channel(screen(sky * skyBlue, block * 0.45F));
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    private static float screen(float first, float second) {
        return 1.0F - (1.0F - clampUnit(first)) * (1.0F - clampUnit(second));
    }

    private static float vanillaBrightness(int level) {
        float normalized = clampLight(level) / 15.0F;
        return normalized / (4.0F - 3.0F * normalized);
    }

    private static int channel(float value) {
        return Math.round(clampUnit(value) * 255.0F);
    }

    private static float clampUnit(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static int clampLight(int value) {
        return Math.max(0, Math.min(15, value));
    }
}

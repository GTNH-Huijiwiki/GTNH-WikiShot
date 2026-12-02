package dev.wikishot.client.gui;

import java.util.Locale;

import net.minecraft.client.resources.I18n;

import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.OutputSettings;

/** Reads the visible numeric fields for both live preview and export submission. */
final class GuiExportInputs {

    private GuiExportInputs() {}

    static CameraInteractionState camera(CameraInteractionState current, String azimuthText, String elevationInput,
        String scaleInput) {
        // Presets and dragging retain more precision than the fields display. Editing a different field
        // must leave those values intact.
        float azimuth = current.azimuth;
        if (!angleText(azimuth).equals(azimuthText)) {
            azimuth = normalize((float) number(azimuthText, "azimuth"));
            if (!Float.isFinite(azimuth)) throw invalid("azimuth");
        }
        float elevation = current.elevation;
        if (!elevationText(elevation).equals(elevationInput)) {
            elevation = (float) number(elevationInput, "elevation");
            if (Math.abs(elevation) >= CameraInteractionState.ELEVATION_LIMIT) throw invalid("elevation");
        }
        double scale = current.orthographicScale;
        if (!scaleText(scale).equals(scaleInput)) {
            scale = number(scaleInput, "scale");
            if (scale < CameraInteractionState.MIN_SCALE || scale > CameraInteractionState.MAX_SCALE) {
                throw invalid("scale");
            }
        }
        if (azimuth == current.azimuth && elevation == current.elevation && scale == current.orthographicScale) {
            return current;
        }
        return new CameraInteractionState(
            current.projection,
            azimuth,
            elevation,
            current.roll,
            scale,
            current.perspectiveDistanceScale,
            current.fieldOfView,
            current.targetOffsetX,
            current.targetOffsetY,
            current.targetOffsetZ,
            current.screenOffsetX,
            current.screenOffsetY);
    }

    static OutputSettings output(OutputSettings current, String widthText, String heightText) {
        int width = dimension(widthText, "width");
        int height = dimension(heightText, "height");
        if ((long) width * height > OutputSettings.MAX_PIXELS) throw invalid("pixels", OutputSettings.MAX_PIXELS);
        return width == current.width && height == current.height ? current
            : new OutputSettings(width, height, current.background, current.fastStructureWebp);
    }

    private static int dimension(String text, String field) {
        try {
            int value = Integer.parseInt(text);
            if (value >= OutputSettings.MIN_DIMENSION && value <= OutputSettings.MAX_DIMENSION) return value;
        } catch (NumberFormatException invalidNumber) {
            // Syntax and range errors use the same field-specific guidance.
        }
        throw invalid(field, OutputSettings.MIN_DIMENSION, OutputSettings.MAX_DIMENSION);
    }

    private static double number(String text, String field) {
        try {
            double value = Double.parseDouble(text);
            if (Double.isFinite(value)) return value;
        } catch (NumberFormatException invalidNumber) {
            // Fall through to the same guidance as for NaN and infinity.
        }
        throw invalid(field);
    }

    private static IllegalArgumentException invalid(String field, Object... arguments) {
        return new IllegalArgumentException(I18n.format("gui.wikishot.input." + field, arguments));
    }

    static String angleText(float value) {
        // Float.toString switches to scientific notation here and fits the 16-character field.
        if (Math.abs(value) >= 1.0e7F) return Float.toString(value);
        return value == (int) value ? Integer.toString((int) value) : String.format(Locale.ROOT, "%.1f", value);
    }

    static String elevationText(float value) {
        String rounded = angleText(value);
        // A legal preset just below the open ±89° boundary must still show a legal input.
        return Math.abs(Float.parseFloat(rounded)) < CameraInteractionState.ELEVATION_LIMIT ? rounded
            : Float.toString(value);
    }

    static String scaleText(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    static float normalize(float value) {
        float normalized = value % 360.0F;
        if (normalized > 180.0F) normalized -= 360.0F;
        if (normalized <= -180.0F) normalized += 360.0F;
        return normalized;
    }
}

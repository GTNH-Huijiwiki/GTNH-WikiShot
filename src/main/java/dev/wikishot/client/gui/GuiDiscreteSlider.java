package dev.wikishot.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

import dev.wikishot.client.gui.contract.SubjectParameter;

/** A compact slider over the finite legal values declared by one subject parameter. */
final class GuiDiscreteSlider extends GuiButton {

    private static final int TRACK_MARGIN = 5;
    private static final int TRACK_HEIGHT = 2;
    private static final int KNOB_WIDTH = 5;
    /** A short click steps the value; moving this far turns the same gesture into direct slider dragging. */
    private static final int DRAG_THRESHOLD = 2;

    private SubjectParameter definition;
    private String selectedValue = "";
    private String dragStartValue = "";
    private boolean dragging;
    private boolean dragActivated;
    private int pressedButton = -1;
    private int pressedMouseX;

    GuiDiscreteSlider(int id) {
        super(id, 0, 0, 20, 18, "");
        visible = false;
    }

    void configure(SubjectParameter nextDefinition, String currentValue) {
        if (dragging && definition != null && definition.id.equals(nextDefinition.id)) return;
        definition = nextDefinition;
        selectedValue = nextDefinition.sanitize(currentValue);
        updateLabel();
    }

    String selectedValue() {
        return selectedValue;
    }

    String selectedDisplayValue() {
        return definition == null ? "" : definition.displayValue(selectedValue);
    }

    boolean beginInteraction(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton != 0 && mouseButton != 1) return false;
        if (!visible || !enabled || !contains(mouseX, mouseY) || definition == null) return false;
        dragging = true;
        dragActivated = false;
        pressedButton = mouseButton;
        pressedMouseX = mouseX;
        dragStartValue = selectedValue;
        return true;
    }

    boolean dragTo(int mouseX, int mouseButton) {
        if (!dragging || pressedButton != 0 || mouseButton != 0) return false;
        if (!dragActivated && Math.abs(mouseX - pressedMouseX) < DRAG_THRESHOLD) return true;
        dragActivated = true;
        selectAt(mouseX);
        return true;
    }

    /**
     * Ends the gesture and returns whether the selected value changed.
     *
     * <p>
     * A click cycles one legal value (left forward, right backward). A left-button gesture that moved far enough
     * keeps the old direct-position slider behavior instead. Cycling wraps at both ends, which makes a two-state
     * parameter a real toggle and lets a multi-state structure be walked in either direction without aiming at the
     * tiny track.
     * </p>
     */
    boolean endInteraction(int mouseButton) {
        if (!dragging || mouseButton != pressedButton) return false;
        if (!dragActivated) step(pressedButton == 1 ? -1 : 1);
        dragging = false;
        pressedButton = -1;
        return !selectedValue.equals(dragStartValue);
    }

    boolean isDragging() {
        return dragging;
    }

    void cancelDrag() {
        dragging = false;
        dragActivated = false;
        pressedButton = -1;
    }

    @Override
    public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
        if (!visible) return;
        String fullLabel = displayString;
        displayString = minecraft.fontRenderer.trimStringToWidth(fullLabel, Math.max(8, width - 8));
        super.drawButton(minecraft, mouseX, mouseY);
        displayString = fullLabel;

        int trackLeft = xPosition + TRACK_MARGIN;
        int trackRight = xPosition + width - TRACK_MARGIN;
        int trackY = yPosition + height - 4;
        drawRect(trackLeft, trackY, trackRight, trackY + TRACK_HEIGHT, 0xFF454545);
        int knobCenter = trackLeft + (int) Math.round((trackRight - trackLeft) * normalizedPosition());
        drawRect(
            knobCenter - KNOB_WIDTH / 2,
            trackY - 1,
            knobCenter + (KNOB_WIDTH + 1) / 2,
            trackY + TRACK_HEIGHT + 1,
            dragging ? 0xFFFFFFFF : 0xFFD0D0D0);
    }

    private void selectAt(int mouseX) {
        long count = optionCount();
        if (count <= 1L) return;
        int trackLeft = xPosition + TRACK_MARGIN;
        int trackWidth = Math.max(1, width - TRACK_MARGIN * 2);
        double normalized = Math.max(0.0D, Math.min(1.0D, (mouseX - trackLeft) / (double) trackWidth));
        long index = Math.round(normalized * (count - 1L));
        selectedValue = valueAt(index);
        updateLabel();
    }

    private void step(int delta) {
        long count = optionCount();
        if (count <= 1L) return;
        long current = indexOf(selectedValue);
        long next = Math.floorMod(current + delta, count);
        selectedValue = valueAt(next);
        updateLabel();
    }

    private double normalizedPosition() {
        long count = optionCount();
        if (count <= 1L) return 0.0D;
        return indexOf(selectedValue) / (double) (count - 1L);
    }

    private long optionCount() {
        if (definition == null) return 0L;
        switch (definition.kind) {
            case INTEGER:
                return (long) definition.maximum - definition.minimum + 1L;
            case BOOLEAN:
                return 2L;
            case ENUM:
                return definition.options.size();
            default:
                return 0L;
        }
    }

    private long indexOf(String value) {
        String sanitized = definition.sanitize(value);
        switch (definition.kind) {
            case INTEGER:
                return Long.parseLong(sanitized) - definition.minimum;
            case BOOLEAN:
                return Boolean.parseBoolean(sanitized) ? 1L : 0L;
            case ENUM:
                for (int index = 0; index < definition.options.size(); index++) {
                    if (definition.options.get(index).value.equals(sanitized)) return index;
                }
                return 0L;
            default:
                return 0L;
        }
    }

    private String valueAt(long index) {
        switch (definition.kind) {
            case INTEGER:
                return Long.toString((long) definition.minimum + index);
            case BOOLEAN:
                return index == 0L ? "false" : "true";
            case ENUM:
                return definition.options.get((int) index).value;
            default:
                return definition.defaultValue;
        }
    }

    private void updateLabel() {
        displayString = definition == null ? "" : definition.displayName + ": " + selectedDisplayValue();
    }

    private boolean contains(int mouseX, int mouseY) {
        return mouseX >= xPosition && mouseX < xPosition + width && mouseY >= yPosition && mouseY < yPosition + height;
    }
}

package dev.wikishot.client.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

import dev.wikishot.client.gui.contract.CameraPreset;

final class GuiPresetDropdown extends GuiButton {

    private static final int MAX_VISIBLE_ROWS = 7;
    private final List<CameraPreset> presets = new ArrayList<>();
    private CameraPreset selected;
    private boolean expanded;
    private int scrollOffset;

    GuiPresetDropdown(int id, int x, int y, int width) {
        super(id, x, y, width, 20, "");
        updateLabel();
    }

    void setPresets(List<CameraPreset> values, String preferredId) {
        presets.clear();
        presets.addAll(values);
        selected = null;
        int selectedIndex = -1;
        for (int index = 0; index < presets.size(); index++) {
            CameraPreset preset = presets.get(index);
            if (preset.id.equals(preferredId)) {
                selected = preset;
                selectedIndex = index;
            }
        }
        if (selected == null && !presets.isEmpty()) selected = presets.get(0);
        scrollOffset = Math.max(0, selectedIndex - MAX_VISIBLE_ROWS + 1);
        clampScroll();
        collapse();
    }

    @Override
    public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
        super.drawButton(minecraft, mouseX, mouseY);
        if (!expanded) return;
        int count = Math.min(MAX_VISIBLE_ROWS, presets.size());
        for (int index = 0; index < count; index++) {
            int rowY = yPosition - (index + 1) * height;
            CameraPreset preset = presets.get(scrollOffset + index);
            boolean hovered = contains(mouseX, mouseY, xPosition, rowY, xPosition + width, rowY + height);
            Gui.drawRect(xPosition, rowY, xPosition + width, rowY + height, hovered ? 0xFF5A5A5A : 0xFF303030);
            String marker = preset.isEditable() ? "* " : "";
            String label = minecraft.fontRenderer.trimStringToWidth(marker + preset.name, width - 10);
            minecraft.fontRenderer.drawStringWithShadow(label, xPosition + 5, rowY + 6, 0xFFFFFF);
        }
    }

    void toggle() {
        expanded = !expanded && !presets.isEmpty();
        updateLabel();
    }

    void collapse() {
        expanded = false;
        updateLabel();
    }

    boolean selectExpandedRow(int mouseX, int mouseY) {
        if (!expanded || mouseX < xPosition || mouseX >= xPosition + width) return false;
        int relative = yPosition - mouseY - 1;
        if (relative < 0) return false;
        int row = relative / height;
        if (row < 0 || row >= Math.min(MAX_VISIBLE_ROWS, presets.size())) return false;
        selected = presets.get(scrollOffset + row);
        collapse();
        return true;
    }

    boolean scroll(int mouseX, int mouseY, int wheelDelta) {
        if (!expanded || wheelDelta == 0) return false;
        int rows = Math.min(MAX_VISIBLE_ROWS, presets.size());
        int menuTop = yPosition - rows * height;
        if (!contains(mouseX, mouseY, xPosition, menuTop, xPosition + width, yPosition)) return false;
        scrollOffset += wheelDelta > 0 ? -1 : 1;
        clampScroll();
        return true;
    }

    CameraPreset selected() {
        return selected;
    }

    void select(CameraPreset preset) {
        if (preset == null) return;
        for (CameraPreset candidate : presets) {
            if (candidate.id.equals(preset.id)) {
                selected = candidate;
                collapse();
                return;
            }
        }
    }

    void clearSelection() {
        selected = null;
        collapse();
    }

    boolean isExpanded() {
        return expanded;
    }

    boolean containsBase(int mouseX, int mouseY) {
        return contains(mouseX, mouseY, xPosition, yPosition, xPosition + width, yPosition + height);
    }

    private void updateLabel() {
        String name = selected == null ? "-" : selected.name;
        displayString = name + (expanded ? "  ^" : "  v");
    }

    private void clampScroll() {
        scrollOffset = Math.max(0, Math.min(scrollOffset, Math.max(0, presets.size() - MAX_VISIBLE_ROWS)));
    }

    private static boolean contains(int x, int y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }
}

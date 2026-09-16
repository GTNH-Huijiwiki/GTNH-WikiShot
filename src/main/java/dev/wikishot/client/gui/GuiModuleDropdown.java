package dev.wikishot.client.gui;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

import dev.wikishot.client.gui.contract.RenderModule;

final class GuiModuleDropdown extends GuiButton {

    private final List<RenderModule> modules;
    private RenderModule selected;
    private boolean expanded;

    GuiModuleDropdown(int id, int x, int y, int width, List<RenderModule> modules) {
        super(id, x, y, width, 20, "");
        if (modules == null || modules.isEmpty()) throw new IllegalArgumentException("Module list cannot be empty");
        this.modules = modules;
        this.selected = modules.get(0);
        updateLabel();
    }

    @Override
    public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
        super.drawButton(minecraft, mouseX, mouseY);
        if (!expanded) return;
        for (int index = 0; index < modules.size(); index++) {
            int rowY = yPosition + height + index * height;
            boolean hovered = mouseX >= xPosition && mouseX < xPosition + width
                && mouseY >= rowY
                && mouseY < rowY + height;
            Gui.drawRect(xPosition, rowY, xPosition + width, rowY + height, hovered ? 0xFF5A5A5A : 0xFF303030);
            String name = modules.get(index)
                .descriptor().displayName;
            minecraft.fontRenderer.drawStringWithShadow(name, xPosition + 6, rowY + 6, 0xFFFFFF);
        }
    }

    void toggle() {
        expanded = !expanded;
        updateLabel();
    }

    void collapse() {
        expanded = false;
        updateLabel();
    }

    boolean selectExpandedRow(int mouseX, int mouseY) {
        if (!expanded || mouseX < xPosition || mouseX >= xPosition + width) return false;
        int relativeY = mouseY - (yPosition + height);
        if (relativeY < 0) return false;
        int index = relativeY / height;
        if (index < 0 || index >= modules.size()) return false;
        selected = modules.get(index);
        collapse();
        return true;
    }

    RenderModule selected() {
        return selected;
    }

    void selectById(String moduleId) {
        if (moduleId == null || moduleId.isEmpty()) return;
        for (RenderModule module : modules) {
            if (module.descriptor().id.equals(moduleId)) {
                selected = module;
                collapse();
                return;
            }
        }
    }

    boolean isExpanded() {
        return expanded;
    }

    boolean containsBase(int mouseX, int mouseY) {
        return mouseX >= xPosition && mouseX < xPosition + width && mouseY >= yPosition && mouseY < yPosition + height;
    }

    private void updateLabel() {
        displayString = selected.descriptor().displayName + (expanded ? "  ^" : "  v");
    }
}

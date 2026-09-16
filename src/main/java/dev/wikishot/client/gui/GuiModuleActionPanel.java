package dev.wikishot.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.ModuleAction;
import dev.wikishot.client.gui.contract.ModuleActionDescriptor;
import dev.wikishot.client.gui.contract.ModuleActionResult;
import dev.wikishot.client.gui.contract.RenderModule;

/** Fixed-capacity button host for actions contributed by the selected module. */
final class GuiModuleActionPanel {

    private static final int BUTTON_FIRST = 400;
    private static final int MAX_ACTIONS = 4;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 4;

    private final Minecraft minecraft;
    private final List<ModuleAction> actions = new ArrayList<>();
    private final GuiButton[] buttons = new GuiButton[MAX_ACTIONS];
    private int left;
    private int top;
    private int right;
    private boolean panelVisible = true;

    GuiModuleActionPanel(Minecraft minecraft) {
        this.minecraft = minecraft;
        for (int index = 0; index < buttons.length; index++) {
            buttons[index] = new GuiButton(BUTTON_FIRST + index, 0, 0, 20, BUTTON_HEIGHT, "");
            buttons[index].visible = false;
        }
    }

    void installButtons(List<GuiButton> destination) {
        Collections.addAll(destination, buttons);
    }

    void setBounds(int left, int top, int right) {
        this.left = left;
        this.top = top;
        this.right = right;
        layout();
    }

    void setModule(RenderModule module) {
        actions.clear();
        if (module != null) {
            List<ModuleAction> contributed = module.moduleActions();
            if (contributed != null) {
                for (ModuleAction action : contributed) {
                    if (action == null) continue;
                    if (actions.size() >= MAX_ACTIONS) {
                        WikiShot.LOG.warn(
                            "Ignoring module GUI actions above limit: module={}, limit={}",
                            module.descriptor().id,
                            MAX_ACTIONS);
                        break;
                    }
                    actions.add(action);
                }
            }
        }
        layout();
        update();
    }

    int height() {
        if (actions.isEmpty()) return 0;
        int rows = (actions.size() + 1) / 2;
        return rows * BUTTON_HEIGHT + (rows - 1) * GAP + GAP;
    }

    void update() {
        for (int index = 0; index < buttons.length; index++) {
            GuiButton button = buttons[index];
            boolean present = index < actions.size();
            button.visible = present && panelVisible;
            if (!present) continue;
            ModuleAction action = actions.get(index);
            button.enabled = action.isEnabled();
            ModuleActionDescriptor descriptor = action.descriptor();
            button.displayString = minecraft.fontRenderer.trimStringToWidth(descriptor.displayName, button.width - 8);
        }
    }

    void setVisible(boolean visible) {
        panelVisible = visible;
        update();
    }

    ModuleActionResult actionPerformed(GuiButton button) {
        int index = button.id - BUTTON_FIRST;
        if (index < 0 || index >= actions.size()) return null;
        ModuleAction action = actions.get(index);
        if (!action.isEnabled()) return ModuleActionResult.failure(action.disabledReason());
        try {
            return action.execute();
        } catch (RuntimeException failure) {
            WikiShot.LOG.error("Module GUI action failed: action={}", action.descriptor().id, failure);
            String message = failure.getMessage();
            return ModuleActionResult.failure(
                message == null || message.isEmpty() ? failure.getClass()
                    .getSimpleName() : message);
        }
    }

    List<String> tooltip(int mouseX, int mouseY) {
        for (int index = 0; index < actions.size(); index++) {
            GuiButton button = buttons[index];
            if (!contains(button, mouseX, mouseY)) continue;
            ModuleAction action = actions.get(index);
            List<String> lines = new ArrayList<>();
            String tooltip = action.descriptor().tooltip;
            if (!tooltip.isEmpty()) lines.add(tooltip);
            if (!action.isEnabled()) lines.add(action.disabledReason());
            return lines;
        }
        return Collections.emptyList();
    }

    private void layout() {
        int availableWidth = Math.max(20, right - left);
        int columns = actions.size() <= 1 ? 1 : 2;
        int buttonWidth = columns == 1 ? availableWidth : (availableWidth - GAP) / 2;
        for (int index = 0; index < buttons.length; index++) {
            int column = index % 2;
            int row = index / 2;
            buttons[index].xPosition = left + (columns == 1 ? 0 : column * (buttonWidth + GAP));
            buttons[index].yPosition = top + row * (BUTTON_HEIGHT + GAP);
            buttons[index].width = buttonWidth;
            buttons[index].height = BUTTON_HEIGHT;
        }
    }

    private static boolean contains(GuiButton button, int mouseX, int mouseY) {
        return button.visible && mouseX >= button.xPosition
            && mouseX < button.xPosition + button.width
            && mouseY >= button.yPosition
            && mouseY < button.yPosition + button.height;
    }
}

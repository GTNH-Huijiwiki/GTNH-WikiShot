package dev.wikishot.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.ModuleActionResult;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameters;

/**
 * Fixed-capacity host for the parameters the selected module declares for the selected subject.
 *
 * <p>
 * The panel knows nothing about modules or machines. It reads a {@link SubjectParameters} snapshot and draws one
 * discrete slider per definition. The slider can only land on values the definition declares, so adding a module
 * with new parameters needs no branch here.
 * </p>
 *
 * <p>
 * The button pool is fixed because {@code GuiScreen} owns its button list and builds it once in
 * {@code initGui}, so the panel shows one page of rows rather than all of them. A subject with more parameters
 * than fit gets a page control; nothing is ever dropped. Paging counts rows, not modules, so a module that grows
 * a fifth parameter needs no change here and none in {@code GuiWikiShot}.
 * </p>
 */
final class GuiSubjectParameterPanel {

    private static final int BUTTON_FIRST = 520;
    /** Rows drawn at once. Everything past this is reachable through the page control, never discarded. */
    private static final int ROWS_PER_PAGE = 4;
    private static final int ROW_HEIGHT = 18;
    private static final int GAP = 3;
    private static final int ARROW_WIDTH = 14;
    /** The header line is drawn just above the first row, inside the range the wheel uses to claim the pointer. */
    private static final int HEADER_OFFSET = 10;
    private static final int RESET_ID = BUTTON_FIRST + ROWS_PER_PAGE;
    private static final int PAGE_PREVIOUS_ID = RESET_ID + 1;
    private static final int PAGE_NEXT_ID = RESET_ID + 2;

    private final Minecraft minecraft;
    private final GuiDiscreteSlider[] sliders = new GuiDiscreteSlider[ROWS_PER_PAGE];
    private final GuiButton resetButton;
    private final GuiButton previousPageButton;
    private final GuiButton nextPageButton;
    private final List<SubjectParameter> rows = new ArrayList<>();
    private int page;
    private RenderModule module;
    private String subjectId = "";
    private SubjectParameters parameters = SubjectParameters.empty("");
    private int left;
    private int top;
    private int right;
    private boolean panelVisible = true;

    GuiSubjectParameterPanel(Minecraft minecraft) {
        this.minecraft = minecraft;
        for (int index = 0; index < sliders.length; index++) {
            sliders[index] = new GuiDiscreteSlider(BUTTON_FIRST + index);
        }
        resetButton = new GuiButton(RESET_ID, 0, 0, 20, ROW_HEIGHT, I18n.format("gui.wikishot.parameter.reset"));
        resetButton.visible = false;
        previousPageButton = new GuiButton(PAGE_PREVIOUS_ID, 0, 0, ARROW_WIDTH, ROW_HEIGHT, "<");
        previousPageButton.visible = false;
        nextPageButton = new GuiButton(PAGE_NEXT_ID, 0, 0, ARROW_WIDTH, ROW_HEIGHT, ">");
        nextPageButton.visible = false;
    }

    private int pageCount() {
        return rows.isEmpty() ? 1 : (rows.size() + ROWS_PER_PAGE - 1) / ROWS_PER_PAGE;
    }

    private int visibleRows() {
        return Math.min(ROWS_PER_PAGE, Math.max(0, rows.size() - page * ROWS_PER_PAGE));
    }

    /** The definition drawn in one on-screen row, or null when that row is empty on this page. */
    private SubjectParameter rowAt(int screenRow) {
        int index = page * ROWS_PER_PAGE + screenRow;
        return index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    void installButtons(List<GuiButton> destination) {
        Collections.addAll(destination, sliders);
        destination.add(resetButton);
        destination.add(previousPageButton);
        destination.add(nextPageButton);
    }

    void setBounds(int left, int top, int right) {
        this.left = left;
        this.top = top;
        this.right = right;
        layout();
    }

    /**
     * Refreshes the rows for the current module and subject.
     *
     * @return true when the row count changed, so the caller can re-lay out whatever this panel displaced
     */
    boolean setSubject(RenderModule selectedModule, RenderSubjectDescriptor selectedSubject) {
        int previousRows = rows.size();
        String nextSubjectId = selectedSubject == null ? "" : selectedSubject.id;
        if (module != selectedModule || !subjectId.equals(nextSubjectId)) {
            page = 0;
            for (GuiDiscreteSlider slider : sliders) slider.cancelDrag();
        }
        module = selectedModule;
        subjectId = nextSubjectId;
        parameters = readParameters();
        rows.clear();
        rows.addAll(parameters.definitions);
        if (page >= pageCount()) page = 0;
        layout();
        update();
        return rows.size() != previousRows;
    }

    private SubjectParameters readParameters() {
        if (module == null || subjectId.isEmpty()) return SubjectParameters.empty(subjectId);
        try {
            SubjectParameters snapshot = module.subjectParameters(subjectId);
            return snapshot == null ? SubjectParameters.empty(subjectId) : snapshot;
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.error(
                "Subject parameter snapshot failed: module={}, subject={}",
                module.descriptor().id,
                subjectId,
                failure);
            return SubjectParameters.empty(subjectId);
        }
    }

    int height() {
        if (rows.isEmpty()) return 0;
        int controlRows = pageCount() > 1 ? 2 : 1;
        return (visibleRows() + controlRows) * (ROW_HEIGHT + GAP) + GAP;
    }

    void setVisible(boolean visible) {
        panelVisible = visible;
        update();
    }

    void update() {
        for (int index = 0; index < sliders.length; index++) {
            SubjectParameter definition = rowAt(index);
            GuiDiscreteSlider slider = sliders[index];
            slider.visible = definition != null && panelVisible;
            slider.enabled = definition != null;
            if (definition == null) continue;
            slider.configure(definition, parameters.value(definition.id));
        }
        boolean paged = pageCount() > 1;
        resetButton.visible = !rows.isEmpty() && panelVisible;
        previousPageButton.visible = paged && panelVisible;
        nextPageButton.visible = paged && panelVisible;
    }

    /** Handles a click on one of this panel's buttons, or returns null when the button is not ours. */
    ModuleActionResult actionPerformed(GuiButton button) {
        if (module == null || subjectId.isEmpty()) return null;
        if (button.id == RESET_ID && !rows.isEmpty()) {
            return invoke("reset", null, null);
        }
        if (button.id == PAGE_PREVIOUS_ID || button.id == PAGE_NEXT_ID) {
            int pages = pageCount();
            if (pages <= 1) return null;
            page = Math.floorMod(page + (button.id == PAGE_NEXT_ID ? 1 : -1), pages);
            layout();
            update();
            // Paging is pure navigation: it must not rebuild the preview, so it asks for no subject refresh.
            return ModuleActionResult.success(
                I18n.format("gui.wikishot.parameter.page", Integer.valueOf(page + 1), Integer.valueOf(pages)),
                false);
        }
        // Slider gestures are intercepted before GuiScreen dispatches button clicks.
        return null;
    }

    boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if ((mouseButton != 0 && mouseButton != 1) || !panelVisible) return false;
        for (GuiDiscreteSlider slider : sliders) {
            if (slider.beginInteraction(mouseX, mouseY, mouseButton)) return true;
        }
        return false;
    }

    boolean mouseDragged(int mouseX, int mouseButton) {
        if (mouseButton != 0) return false;
        for (GuiDiscreteSlider slider : sliders) {
            if (slider.dragTo(mouseX, mouseButton)) return true;
        }
        return false;
    }

    ModuleActionResult mouseReleased(int mouseButton) {
        if (mouseButton != 0 && mouseButton != 1) return null;
        for (int index = 0; index < sliders.length; index++) {
            GuiDiscreteSlider slider = sliders[index];
            if (!slider.isDragging()) continue;
            SubjectParameter definition = rowAt(index);
            boolean changed = slider.endInteraction(mouseButton);
            if (!changed || definition == null) return null;
            return invoke("apply", definition, slider.selectedValue());
        }
        return null;
    }

    /**
     * Mouse-wheel paging for the parameter rows.
     *
     * <p>
     * This is pure navigation: it changes which page of the same {@link SubjectParameters} snapshot is shown and
     * nothing else. It never applies a value, never asks the module for a new snapshot and never touches the camera,
     * the output settings or the export path. The preview is not rebuilt either, because {@code GuiWikiShot} only
     * re-renders when a revision moves and paging does not move one.
     * </p>
     *
     * <p>
     * The page buttons keep their own wrap-around behaviour; the wheel deliberately stops at both ends instead, so a
     * long parameter list cannot be walked in circles by accident.
     * </p>
     *
     * @return true when this panel owns the event, so the host stops dispatching it
     */
    boolean scroll(int mouseX, int mouseY, int wheelDelta) {
        if (wheelDelta == 0) return false;
        if (!panelVisible || rows.isEmpty()) return false;
        int pages = pageCount();
        if (pages <= 1) return false;
        // A gesture in progress stays intact: rebinding the rows under the pointer would move the row being dragged
        // onto a different parameter.
        for (GuiDiscreteSlider slider : sliders) {
            if (slider.isDragging()) return false;
        }
        if (!containsPanel(mouseX, mouseY)) return false;
        int next = page + (wheelDelta > 0 ? -1 : 1);
        // At either end the panel still owns the wheel - it just does not move.
        if (next < 0 || next >= pages) return true;
        page = next;
        // Rebind in the same event rather than waiting for the next frame, so the rows, the tooltips and the page
        // header can never disagree for even one frame.
        layout();
        update();
        return true;
    }

    /** The panel's own footprint: its header line, the visible rows and the page control underneath them. */
    private boolean containsPanel(int mouseX, int mouseY) {
        return mouseX >= left && mouseX < right && mouseY >= top - HEADER_OFFSET && mouseY < top + height();
    }

    private ModuleActionResult invoke(String operation, SubjectParameter definition, String value) {
        try {
            ModuleActionResult result = "reset".equals(operation) ? module.resetSubjectParameters(subjectId)
                : module.applySubjectParameter(subjectId, definition.id, value);
            parameters = readParameters();
            update();
            return result == null ? ModuleActionResult.failure(I18n.format("gui.wikishot.parameter.no_result"))
                : result;
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.error(
                "Subject parameter change failed: module={}, subject={}, operation={}, parameter={}, value={}",
                module.descriptor().id,
                subjectId,
                operation,
                definition == null ? "" : definition.id,
                value,
                failure);
            String message = failure.getMessage();
            return ModuleActionResult.failure(
                message == null || message.isEmpty() ? failure.getClass()
                    .getSimpleName() : message);
        }
    }

    List<String> tooltip(int mouseX, int mouseY) {
        for (int index = 0; index < sliders.length; index++) {
            SubjectParameter definition = rowAt(index);
            if (definition == null || !contains(sliders[index], mouseX, mouseY)) continue;
            List<String> lines = new ArrayList<>();
            lines.add(definition.displayName + ": " + sliders[index].selectedDisplayValue());
            if (!definition.tooltip.isEmpty()) lines.add(definition.tooltip);
            lines.add(I18n.format("gui.wikishot.parameter.interaction_hint"));
            if (definition.kind == SubjectParameter.Kind.INTEGER) {
                lines.add(I18n.format("gui.wikishot.parameter.range", definition.minimum, definition.maximum));
            }
            return lines;
        }
        if (contains(resetButton, mouseX, mouseY)) {
            return Collections.singletonList(I18n.format("gui.wikishot.parameter.reset_hint"));
        }
        if (contains(previousPageButton, mouseX, mouseY) || contains(nextPageButton, mouseX, mouseY)) {
            return Collections.singletonList(
                I18n.format("gui.wikishot.parameter.page", Integer.valueOf(page + 1), Integer.valueOf(pageCount())));
        }
        return Collections.emptyList();
    }

    void draw() {
        if (rows.isEmpty() || !panelVisible) return;
        String header = pageCount() > 1
            ? I18n
                .format("gui.wikishot.parameter.header_paged", Integer.valueOf(page + 1), Integer.valueOf(pageCount()))
            : I18n.format("gui.wikishot.parameter.header");
        minecraft.fontRenderer.drawString(header, left, top - HEADER_OFFSET, 0xB0B0B0);
    }

    private void layout() {
        int availableWidth = Math.max(40, right - left);
        for (int index = 0; index < sliders.length; index++) {
            GuiDiscreteSlider slider = sliders[index];
            slider.xPosition = left;
            slider.yPosition = top + index * (ROW_HEIGHT + GAP);
            slider.width = availableWidth;
            slider.height = ROW_HEIGHT;
        }
        int controlsTop = top + visibleRows() * (ROW_HEIGHT + GAP);
        resetButton.xPosition = left;
        resetButton.yPosition = controlsTop;
        resetButton.width = availableWidth;
        resetButton.height = ROW_HEIGHT;
        int pageTop = controlsTop + ROW_HEIGHT + GAP;
        previousPageButton.xPosition = left;
        previousPageButton.yPosition = pageTop;
        previousPageButton.width = ARROW_WIDTH;
        previousPageButton.height = ROW_HEIGHT;
        nextPageButton.xPosition = left + availableWidth - ARROW_WIDTH;
        nextPageButton.yPosition = pageTop;
        nextPageButton.width = ARROW_WIDTH;
        nextPageButton.height = ROW_HEIGHT;
    }

    private static boolean contains(GuiButton button, int mouseX, int mouseY) {
        return button.visible && mouseX >= button.xPosition
            && mouseX < button.xPosition + button.width
            && mouseY >= button.yPosition
            && mouseY < button.yPosition + button.height;
    }
}

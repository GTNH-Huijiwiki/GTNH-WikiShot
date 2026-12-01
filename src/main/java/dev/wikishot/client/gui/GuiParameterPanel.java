package dev.wikishot.client.gui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;

import org.lwjgl.input.Keyboard;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.BackgroundColorPreset;
import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.render.CameraState;

/** GUI-4 camera, preset and output state. Values stay relative until the selected module resolves them. */
final class GuiParameterPanel {

    static final int BUTTON_AUTO_FIT = 100;
    static final int BUTTON_RESET = 101;
    static final int BUTTON_SAVE_PRESET = 102;
    static final int BUTTON_UPDATE_PRESET = 103;
    static final int BUTTON_DELETE_PRESET = 104;
    static final int BUTTON_SIZE = 105;
    static final int BUTTON_EXPORT_STRUCTURE = 106;
    static final int BUTTON_IMAGE_FORMAT = 130;
    private static final int FORMAT_BUTTON_WIDTH = 44;
    /** Just past the reset button on the camera row. */
    private static final int FORMAT_LEFT_OFFSET = 275;
    static final int BUTTON_EXPORT = 107;
    static final int BUTTON_PRESET = 108;
    static final int BUTTON_BACKGROUND = 109;
    private static final int BUTTON_QUICK_VIEW_FIRST = 110;
    private static final String[] QUICK_VIEW_LABELS = { "F", "B", "L", "R", "U", "D", "FL", "FR", "BL", "BR" };
    private static final int[] SIZE_PRESETS = { 256, 512, 1024, 2048, 4096 };

    /**
     * The narrowest this panel can be without letting its own controls overlap.
     *
     * <p>
     * The host splits the bottom control area between this panel and the subject parameter column, so the width is no
     * longer "everything that is left". The last row ends with the background dropdown and the export button may sit
     * directly behind it, which is what sets the floor.
     * </p>
     */
    static final int MINIMUM_WIDTH = 450;
    /** Preferred width: the host gives this panel the extra room when the window is wide enough. */
    static final int PREFERRED_WIDTH = 500;
    private static final int BACKGROUND_DROPDOWN_WIDTH = 150;
    /** Left edge of the export button when the panel is at {@link #MINIMUM_WIDTH}. */
    private static final int EXPORT_LEFT_OFFSET = 370;

    private final Minecraft minecraft;
    private final CameraPresetStore presetStore;
    private final BackgroundColorStore backgroundStore;
    private final GuiTextField azimuthField;
    private final GuiTextField elevationField;
    private final GuiTextField scaleField;
    private final GuiTextField presetNameField;
    private final GuiTextField widthField;
    private final GuiTextField heightField;
    private final GuiTextField colorField;
    private final GuiPresetDropdown presetDropdown;
    private final GuiBackgroundDropdown backgroundDropdown;
    private final GuiButton autoFitButton;
    private final GuiButton resetButton;
    private final GuiButton savePresetButton;
    private final GuiButton updatePresetButton;
    private final GuiButton deletePresetButton;
    private final GuiButton sizeButton;
    private final GuiButton exportButton;
    /** Only offered by modules whose subjects are block structures; see RenderModule.supportsStructureExport. */
    private final GuiButton structureButton;
    private final GuiButton formatButton;
    private ExportFormat imageFormat = ExportFormat.PNG;
    private final GuiButton[] quickViewButtons = new GuiButton[QUICK_VIEW_LABELS.length];
    private RenderModule module;
    private CameraInteractionState camera = CameraInteractionState.orthographic(-35.0F, 15.0F);
    private OutputSettings output = new OutputSettings(1024, 1024, BackgroundSettings.transparent());
    private long revision;
    private int left;
    private int top;
    private int right;
    private boolean deleteArmed;
    private boolean exportRequested;
    private boolean structureExportRequested;
    private boolean structureEnqueueRequested;
    private boolean enqueueRequested;
    private String status = "";
    /**
     * The background whose delete glyph is armed, by identifier.
     *
     * <p>
     * Deliberately its own field rather than a reuse of {@link #deleteArmed}: the camera preset confirmation and the
     * background confirmation are two different decisions on two different objects, and a click on one of them must
     * never be read as a confirmation of the other.
     * </p>
     */
    private String backgroundDeleteArmedId = "";

    GuiParameterPanel(Minecraft minecraft) {
        this.minecraft = minecraft;
        presetStore = new CameraPresetStore(minecraft.mcDataDir);
        backgroundStore = new BackgroundColorStore(minecraft.mcDataDir);
        azimuthField = field(16);
        elevationField = field(16);
        scaleField = field(16);
        presetNameField = field(64);
        widthField = field(5);
        heightField = field(5);
        colorField = field(6);
        presetDropdown = new GuiPresetDropdown(BUTTON_PRESET, 0, 0, 145);
        backgroundDropdown = new GuiBackgroundDropdown(BUTTON_BACKGROUND, 0, 0, BACKGROUND_DROPDOWN_WIDTH);
        backgroundDropdown.setCustoms(backgroundStore.colors());
        autoFitButton = new GuiButton(BUTTON_AUTO_FIT, 0, 0, 58, 20, I18n.format("gui.wikishot.auto_fit"));
        resetButton = new GuiButton(BUTTON_RESET, 0, 0, 50, 20, I18n.format("gui.wikishot.reset_camera"));
        savePresetButton = new GuiButton(BUTTON_SAVE_PRESET, 0, 0, 42, 20, I18n.format("gui.wikishot.preset_save"));
        updatePresetButton = new GuiButton(
            BUTTON_UPDATE_PRESET,
            0,
            0,
            48,
            20,
            I18n.format("gui.wikishot.preset_update"));
        deletePresetButton = new GuiButton(
            BUTTON_DELETE_PRESET,
            0,
            0,
            42,
            20,
            I18n.format("gui.wikishot.preset_delete"));
        sizeButton = new GuiButton(BUTTON_SIZE, 0, 0, 62, 20, "");
        exportButton = new GuiButton(BUTTON_EXPORT, 0, 0, 80, 20, I18n.format("gui.wikishot.export_image", "PNG"));
        structureButton = new GuiButton(
            BUTTON_EXPORT_STRUCTURE,
            0,
            0,
            80,
            20,
            I18n.format("gui.wikishot.export_structure"));
        formatButton = new GuiButton(BUTTON_IMAGE_FORMAT, 0, 0, FORMAT_BUTTON_WIDTH, 20, "");
        for (int index = 0; index < quickViewButtons.length; index++) {
            quickViewButtons[index] = new GuiButton(
                BUTTON_QUICK_VIEW_FIRST + index,
                0,
                0,
                20,
                20,
                QUICK_VIEW_LABELS[index]);
        }
        syncFields();
    }

    void setBounds(int left, int top, int right) {
        this.left = left;
        this.top = top;
        this.right = right;
        int quickRow = top + 10;
        for (int index = 0; index < quickViewButtons.length; index++) {
            quickViewButtons[index].xPosition = left + index * 23;
            quickViewButtons[index].yPosition = quickRow;
        }

        int row1 = top + 44;
        azimuthField.xPosition = left;
        azimuthField.yPosition = row1;
        azimuthField.width = 44;
        elevationField.xPosition = left + 51;
        elevationField.yPosition = row1;
        elevationField.width = 44;
        scaleField.xPosition = left + 102;
        scaleField.yPosition = row1;
        scaleField.width = 48;
        autoFitButton.xPosition = left + 157;
        autoFitButton.yPosition = row1;
        resetButton.xPosition = left + 222;
        resetButton.yPosition = row1;
        // The room left at the end of the camera row, which is the nearest free space to the export button.
        formatButton.xPosition = Math.max(left + FORMAT_LEFT_OFFSET, right - formatButton.width);
        formatButton.yPosition = row1;

        int row2 = top + 78;
        presetDropdown.xPosition = left;
        presetDropdown.yPosition = row2;
        presetNameField.xPosition = left + 152;
        presetNameField.yPosition = row2;
        presetNameField.width = Math.max(58, Math.min(110, right - left - 300));
        int actionX = presetNameField.xPosition + presetNameField.width + 6;
        savePresetButton.xPosition = actionX;
        savePresetButton.yPosition = row2;
        updatePresetButton.xPosition = actionX + 46;
        updatePresetButton.yPosition = row2;
        deletePresetButton.xPosition = actionX + 98;
        deletePresetButton.yPosition = row2;

        int row3 = top + 112;
        sizeButton.xPosition = left;
        sizeButton.yPosition = row3;
        widthField.xPosition = left + 66;
        widthField.yPosition = row3;
        widthField.width = 42;
        heightField.xPosition = left + 112;
        heightField.yPosition = row3;
        heightField.width = 42;
        colorField.xPosition = left + 158;
        colorField.yPosition = row3;
        colorField.width = 52;
        backgroundDropdown.xPosition = left + 214;
        backgroundDropdown.yPosition = row3;
        backgroundDropdown.width = BACKGROUND_DROPDOWN_WIDTH;
        // Right-align the export button while the panel is wide, and fall back to the end of the row when the host
        // had to split the control area on a narrow window. EXPORT_LEFT_OFFSET keeps it clear of the dropdown.
        exportButton.xPosition = Math.max(left + EXPORT_LEFT_OFFSET, right - exportButton.width);
        exportButton.yPosition = row3;
        // At the end of the quick-view row, which is the only row with room to spare: the preset and output rows are
        // already full at the usual GUI scales.
        structureButton.xPosition = Math.max(left + quickViewButtons.length * 23 + 2, right - structureButton.width);
        structureButton.yPosition = quickRow;
    }

    void installButtons(List<GuiButton> buttons) {
        for (GuiButton quickViewButton : quickViewButtons) buttons.add(quickViewButton);
        buttons.add(autoFitButton);
        buttons.add(resetButton);
        buttons.add(savePresetButton);
        buttons.add(updatePresetButton);
        buttons.add(deletePresetButton);
        buttons.add(sizeButton);
        buttons.add(exportButton);
        buttons.add(structureButton);
        buttons.add(formatButton);
        // Draw the dropdowns last so their expanded rows stay above the other controls.
        buttons.add(presetDropdown);
        buttons.add(backgroundDropdown);
    }

    void setButtonsVisible(boolean visible) {
        for (GuiButton quickViewButton : quickViewButtons) quickViewButton.visible = visible;
        autoFitButton.visible = visible;
        resetButton.visible = visible;
        savePresetButton.visible = visible;
        updatePresetButton.visible = visible;
        deletePresetButton.visible = visible;
        sizeButton.visible = visible;
        exportButton.visible = visible;
        formatButton.visible = visible;
        structureButton.visible = visible && supportsStructureExport();
        presetDropdown.visible = visible;
        backgroundDropdown.visible = visible;
        if (!visible) {
            presetDropdown.collapse();
            collapseBackground();
        }
    }

    void setModule(RenderModule selectedModule) {
        if (selectedModule == null) return;
        if (module != null && module.descriptor().id.equals(selectedModule.descriptor().id)) return;
        module = selectedModule;
        camera = module.defaultCamera();
        // A different module is a different context: drop any half-confirmed background deletion with it.
        collapseBackground();
        reloadPresets(null);
        syncFields();
        changed();
    }

    void draw() {
        minecraft.fontRenderer.drawString(I18n.format("gui.wikishot.quick_views"), left, top, 0xB8B8B8);
        minecraft.fontRenderer.drawString(I18n.format("gui.wikishot.camera_values"), left, top + 34, 0xB8B8B8);
        minecraft.fontRenderer.drawString(I18n.format("gui.wikishot.camera_preset"), left, top + 68, 0xB8B8B8);
        minecraft.fontRenderer.drawString(I18n.format("gui.wikishot.output"), left, top + 102, 0xB8B8B8);
        azimuthField.drawTextBox();
        elevationField.drawTextBox();
        scaleField.drawTextBox();
        presetNameField.drawTextBox();
        widthField.drawTextBox();
        heightField.drawTextBox();
        colorField.drawTextBox();
        CameraPreset selected = presetDropdown.selected();
        boolean editable = selected != null && selected.isEditable();
        updatePresetButton.enabled = editable;
        deletePresetButton.enabled = editable;
        exportButton.enabled = module != null;
        structureButton.enabled = module != null;
        formatButton.displayString = imageFormat == ExportFormat.PNG ? "PNG"
            : supportsStructureExport() && output.fastStructureWebp ? I18n.format("gui.wikishot.webp_fast") : "WebP";
        exportButton.displayString = I18n.format("gui.wikishot.export_image", formatButton.displayString);
        sizeButton.displayString = output.width == output.height ? output.width + "²"
            : I18n.format("gui.wikishot.custom");
        if (!status.isEmpty()) {
            String clipped = minecraft.fontRenderer.trimStringToWidth(status, Math.max(1, right - left));
            minecraft.fontRenderer.drawString(clipped, left, top + 136, 0x9FAFC0);
        } else if (isPresetModified()) {
            minecraft.fontRenderer.drawString(I18n.format("gui.wikishot.preset_modified"), left, top + 136, 0xE0C080);
        }
    }

    void updateCursor() {
        azimuthField.updateCursorCounter();
        elevationField.updateCursorCounter();
        scaleField.updateCursorCounter();
        presetNameField.updateCursorCounter();
        widthField.updateCursorCounter();
        heightField.updateCursorCounter();
        colorField.updateCursorCounter();
    }

    boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
        azimuthField.mouseClicked(mouseX, mouseY, mouseButton);
        elevationField.mouseClicked(mouseX, mouseY, mouseButton);
        scaleField.mouseClicked(mouseX, mouseY, mouseButton);
        presetNameField.mouseClicked(mouseX, mouseY, mouseButton);
        widthField.mouseClicked(mouseX, mouseY, mouseButton);
        heightField.mouseClicked(mouseX, mouseY, mouseButton);
        colorField.mouseClicked(mouseX, mouseY, mouseButton);
        return contains(mouseX, mouseY, left, top, right, top + 156);
    }

    boolean keyTyped(char character, int keyCode) {
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            // Enter is the only way to commit the colour field: the preview must not follow every half-typed value,
            // and the colour file must not be written per keystroke.
            if (colorField.isFocused()) {
                commitBackgroundInput();
                return true;
            }
            if (backgroundDropdown.isExpanded()) {
                collapseBackground();
                return true;
            }
        }
        boolean handled = azimuthField.textboxKeyTyped(character, keyCode);
        handled |= elevationField.textboxKeyTyped(character, keyCode);
        handled |= scaleField.textboxKeyTyped(character, keyCode);
        handled |= presetNameField.textboxKeyTyped(character, keyCode);
        handled |= widthField.textboxKeyTyped(character, keyCode);
        handled |= heightField.textboxKeyTyped(character, keyCode);
        handled |= colorField.textboxKeyTyped(character, keyCode);
        if (handled) {
            applyCameraInput();
            applySizeInput();
        }
        return handled;
    }

    void actionPerformed(GuiButton button) {
        status = "";
        if (button.id != BUTTON_DELETE_PRESET) deleteArmed = false;
        if (button.id >= BUTTON_QUICK_VIEW_FIRST && button.id < BUTTON_QUICK_VIEW_FIRST + quickViewButtons.length) {
            applyQuickView(button.id - BUTTON_QUICK_VIEW_FIRST);
            return;
        }
        switch (button.id) {
            case BUTTON_AUTO_FIT -> autoFit();
            case BUTTON_RESET -> resetCamera();
            case BUTTON_SAVE_PRESET -> savePreset();
            case BUTTON_UPDATE_PRESET -> updatePreset();
            case BUTTON_DELETE_PRESET -> deletePreset();
            case BUTTON_SIZE -> cycleSize();
            case BUTTON_EXPORT -> {
                if (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)) {
                    enqueueRequested = true;
                } else exportRequested = true;
            }
            case BUTTON_IMAGE_FORMAT -> {
                if (supportsStructureExport()
                    && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT))) {
                    output = output.withFastStructureWebp(!output.fastStructureWebp);
                    imageFormat = ExportFormat.WEBP;
                } else imageFormat = imageFormat == ExportFormat.PNG ? ExportFormat.WEBP : ExportFormat.PNG;
            }
            case BUTTON_EXPORT_STRUCTURE -> {
                if (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)) {
                    structureEnqueueRequested = true;
                } else structureExportRequested = true;
            }
            case BUTTON_PRESET -> {
                // Only one dropdown can be open, and closing the background list cancels a pending deletion.
                collapseBackground();
                presetDropdown.toggle();
            }
            case BUTTON_BACKGROUND -> {
                presetDropdown.collapse();
                cancelBackgroundDelete();
                backgroundDropdown.toggle();
            }
            default -> {
                return;
            }
        }
    }

    boolean selectExpandedPreset(int mouseX, int mouseY) {
        if (!presetDropdown.selectExpandedRow(mouseX, mouseY)) return false;
        applyPreset(presetDropdown.selected());
        return true;
    }

    boolean isPresetExpanded() {
        return presetDropdown.isExpanded();
    }

    boolean isPresetBase(int mouseX, int mouseY) {
        return presetDropdown.containsBase(mouseX, mouseY);
    }

    void collapsePreset() {
        presetDropdown.collapse();
    }

    boolean scrollPreset(int mouseX, int mouseY, int wheelDelta) {
        return presetDropdown.scroll(mouseX, mouseY, wheelDelta);
    }

    boolean isBackgroundExpanded() {
        return backgroundDropdown.isExpanded();
    }

    boolean isBackgroundBase(int mouseX, int mouseY) {
        return backgroundDropdown.containsBase(mouseX, mouseY);
    }

    /** Closes the background list and drops any half-confirmed deletion with it. */
    void collapseBackground() {
        backgroundDropdown.collapse();
        cancelBackgroundDelete();
    }

    /** Called when the screen closes so no pending confirmation survives the session. */
    void cancelPendingBackgroundDelete() {
        collapseBackground();
    }

    boolean scrollBackground(int mouseX, int mouseY, int wheelDelta) {
        return backgroundDropdown.scroll(mouseX, mouseY, wheelDelta);
    }

    /**
     * Applies a click inside the open background list.
     *
     * <p>
     * The expanded rows are drawn above every other control, so a click that lands on one of them has to be consumed
     * here; otherwise it would also press whatever button happens to sit underneath.
     * </p>
     *
     * @return true when the list handled the click
     */
    boolean selectExpandedBackground(int mouseX, int mouseY) {
        GuiBackgroundDropdown.RowHit hit = backgroundDropdown.hitTest(mouseX, mouseY);
        if (hit == null) return false;
        if (hit.zone == GuiBackgroundDropdown.Zone.DELETE && hit.preset != null) {
            if (hit.preset.id.equals(backgroundDeleteArmedId)) {
                deleteBackgroundColor(hit.preset);
            } else {
                armBackgroundDelete(hit.preset);
            }
            return true;
        }
        collapseBackground();
        if (hit.preset != null) {
            selectCustomBackground(hit.preset);
        } else if (hit.builtIn != null) {
            selectBuiltInBackground(hit.builtIn);
        }
        return true;
    }

    private void armBackgroundDelete(BackgroundColorPreset preset) {
        backgroundDeleteArmedId = preset.id;
        backgroundDropdown.setArmedDelete(preset.id);
        status = I18n.format("gui.wikishot.background.delete_confirm");
    }

    private void cancelBackgroundDelete() {
        backgroundDeleteArmedId = "";
        backgroundDropdown.setArmedDelete("");
    }

    private void selectCustomBackground(BackgroundColorPreset preset) {
        applyBackground(preset.toBackground(), "gui.wikishot.background.applied", preset.name);
    }

    private void selectBuiltInBackground(GuiBackgroundDropdown.BuiltIn builtIn) {
        applyBackground(builtIn.background(), "gui.wikishot.background.applied", builtIn.label());
    }

    /** Publishes a new background. Only the background changes; the size and the camera keep their values. */
    private void applyBackground(BackgroundSettings background, String statusKey, String statusArgument) {
        OutputSettings parsed = new OutputSettings(output.width, output.height, background, output.fastStructureWebp);
        boolean changed = !sameOutput(output, parsed);
        output = parsed;
        syncBackgroundFields();
        // Re-selecting the background that is already active is a no-op for the preview: no pointless re-render.
        if (changed) changedWithoutFieldSync();
        status = I18n.format(statusKey, statusArgument);
    }

    /**
     * Commits the hex field as the output background.
     *
     * <p>
     * Enter validates, then either selects an existing entry or saves a new custom colour - it never duplicates one.
     * Pure black and pure white are the built-in backgrounds, so typing those selects them instead of saving a copy.
     * An unreadable value only shows a status line and leaves the output untouched.
     * </p>
     */
    private void commitBackgroundInput() {
        String text = colorField.getText() == null ? ""
            : colorField.getText()
                .trim();
        if (!text.matches("[0-9a-fA-F]{6}")) {
            syncBackgroundFields();
            status = I18n.format("gui.wikishot.background.invalid");
            return;
        }
        int rgb = Integer.parseInt(text, 16);
        int red = rgb >>> 16 & 255;
        int green = rgb >>> 8 & 255;
        int blue = rgb & 255;
        if (red == 0 && green == 0 && blue == 0) {
            selectBuiltInBackground(GuiBackgroundDropdown.BuiltIn.BLACK);
            return;
        }
        if (red == 255 && green == 255 && blue == 255) {
            selectBuiltInBackground(GuiBackgroundDropdown.BuiltIn.WHITE);
            return;
        }
        BackgroundColorPreset existing = backgroundStore.findByRgb(red, green, blue);
        if (existing != null) {
            selectCustomBackground(existing);
            return;
        }
        if (backgroundStore.isFull()) {
            syncBackgroundFields();
            status = I18n
                .format("gui.wikishot.background.limit", Integer.valueOf(BackgroundColorStore.MAX_CUSTOM_COLORS));
            return;
        }
        try {
            BackgroundColorPreset created = backgroundStore.create(red, green, blue);
            selectCustomBackground(created);
        } catch (IOException | RuntimeException failure) {
            syncBackgroundFields();
            status = summarize(failure);
            WikiShot.LOG.warn("Failed to save custom background colour {}", text, failure);
        }
    }

    private void deleteBackgroundColor(BackgroundColorPreset preset) {
        cancelBackgroundDelete();
        BackgroundSettings background = output.background;
        boolean wasSelected = !background.transparent
            && preset.matches(background.red, background.green, background.blue);
        try {
            backgroundStore.delete(preset);
        } catch (IOException failure) {
            syncBackgroundFields();
            status = summarize(failure);
            WikiShot.LOG.warn("Failed to delete custom background colour {}", preset.name, failure);
            return;
        }
        if (!wasSelected) {
            syncBackgroundFields();
            status = I18n.format("gui.wikishot.background.deleted", preset.name);
            return;
        }
        // The colour the output was using is gone, so fall back to transparent rather than keeping an output nobody
        // can select or manage any more.
        output = new OutputSettings(
            output.width,
            output.height,
            GuiBackgroundDropdown.BuiltIn.TRANSPARENT.background(),
            output.fastStructureWebp);
        syncBackgroundFields();
        changedWithoutFieldSync();
        status = I18n.format("gui.wikishot.background.reverted", preset.name);
    }

    void rotate(int deltaX, int deltaY) {
        setCamera(
            copyCamera(
                normalize(camera.azimuth + deltaX * 0.55F),
                clamp(camera.elevation - deltaY * 0.45F, -85.0F, 85.0F),
                camera.orthographicScale,
                camera.targetOffsetX,
                camera.targetOffsetY,
                camera.targetOffsetZ));
    }

    /** Moves the finished composition in screen space; fractions are relative to the rendered image dimensions. */
    void pan(double deltaX, double deltaY) {
        setCamera(
            copyCamera(
                camera.azimuth,
                camera.elevation,
                camera.orthographicScale,
                camera.targetOffsetX,
                camera.targetOffsetY,
                camera.targetOffsetZ,
                clamp(camera.screenOffsetX + deltaX, -1.5D, 1.5D),
                clamp(camera.screenOffsetY + deltaY, -1.5D, 1.5D)));
    }

    void zoom(int wheelDelta) {
        double factor = wheelDelta > 0 ? 0.90D : 1.10D;
        setCamera(
            copyCamera(
                camera.azimuth,
                camera.elevation,
                clamp(camera.orthographicScale * factor, 0.20D, 5.0D),
                camera.targetOffsetX,
                camera.targetOffsetY,
                camera.targetOffsetZ));
    }

    void finishCameraInteraction() {
        revision++;
    }

    CameraInteractionState camera() {
        return camera;
    }

    OutputSettings output() {
        return output;
    }

    long revision() {
        return revision;
    }

    boolean consumeExportRequested() {
        boolean requested = exportRequested;
        exportRequested = false;
        return requested;
    }

    boolean consumeStructureExportRequested() {
        boolean requested = structureExportRequested;
        structureExportRequested = false;
        return requested;
    }

    boolean consumeStructureEnqueueRequested() {
        boolean requested = structureEnqueueRequested;
        structureEnqueueRequested = false;
        return requested;
    }

    /** What the picture export, queue and filtered batch actions write. */
    ExportFormat imageFormat() {
        return imageFormat;
    }

    void setImageFormat(ExportFormat value) {
        imageFormat = value != null && value.isImage() ? value : ExportFormat.PNG;
    }

    void setFastStructureWebp(boolean fast) {
        output = output.withFastStructureWebp(fast);
    }

    private boolean supportsStructureExport() {
        return module != null && module.supportsStructureExport();
    }

    boolean consumeEnqueueRequested() {
        boolean requested = enqueueRequested;
        enqueueRequested = false;
        return requested;
    }

    void showStatus(String message) {
        status = message == null ? "" : message;
    }

    String tooltip(int mouseX, int mouseY) {
        if (module == null) return "";
        if (supportsStructureExport() && formatButton.visible
            && contains(
                mouseX,
                mouseY,
                formatButton.xPosition,
                formatButton.yPosition,
                formatButton.xPosition + formatButton.width,
                formatButton.yPosition + formatButton.height))
            return I18n.format("gui.wikishot.webp_speed_hint");
        if (contains(
            mouseX,
            mouseY,
            exportButton.xPosition,
            exportButton.yPosition,
            exportButton.xPosition + exportButton.width,
            exportButton.yPosition + exportButton.height)) return I18n.format("gui.wikishot.export_hint");
        if (structureButton.visible && contains(
            mouseX,
            mouseY,
            structureButton.xPosition,
            structureButton.yPosition,
            structureButton.xPosition + structureButton.width,
            structureButton.yPosition + structureButton.height))
            return I18n.format("gui.wikishot.export_structure_hint");
        if (contains(
            mouseX,
            mouseY,
            backgroundDropdown.xPosition,
            backgroundDropdown.yPosition,
            backgroundDropdown.xPosition + backgroundDropdown.width,
            backgroundDropdown.yPosition + backgroundDropdown.height)
            || contains(
                mouseX,
                mouseY,
                colorField.xPosition,
                colorField.yPosition,
                colorField.xPosition + colorField.width,
                colorField.yPosition + colorField.height)) {
            return I18n.format(
                "gui.wikishot.background.tooltip",
                Integer.valueOf(backgroundStore.size()),
                Integer.valueOf(BackgroundColorStore.MAX_CUSTOM_COLORS));
        }
        List<CameraPreset> quickViews = module.builtInCameraPresets();
        for (int index = 0; index < quickViewButtons.length && index < quickViews.size(); index++) {
            GuiButton button = quickViewButtons[index];
            if (contains(
                mouseX,
                mouseY,
                button.xPosition,
                button.yPosition,
                button.xPosition + button.width,
                button.yPosition + button.height)) return quickViews.get(index).name;
        }
        return "";
    }

    private GuiTextField field(int maximumLength) {
        GuiTextField field = new GuiTextField(minecraft.fontRenderer, 0, 0, 1, 20);
        field.setMaxStringLength(maximumLength);
        return field;
    }

    private void applyCameraInput() {
        try {
            float azimuth = Float.parseFloat(azimuthField.getText());
            float elevation = Float.parseFloat(elevationField.getText());
            double scale = Double.parseDouble(scaleField.getText());
            if (elevation > -89.0F && elevation < 89.0F && scale >= 0.05D && scale <= 20.0D) {
                CameraInteractionState parsed = copyCamera(
                    normalize(azimuth),
                    elevation,
                    scale,
                    camera.targetOffsetX,
                    camera.targetOffsetY,
                    camera.targetOffsetZ,
                    camera.screenOffsetX,
                    camera.screenOffsetY);
                if (!sameCamera(camera, parsed)) {
                    camera = parsed;
                    changedWithoutFieldSync();
                }
            }
        } catch (NumberFormatException ignored) {}
    }

    /**
     * Applies the width and height fields.
     *
     * <p>
     * This used to share one try block with the colour field, which silently tied the size to the colour being valid.
     * The two are independent now, and the colour only changes on Enter.
     * </p>
     */
    private void applySizeInput() {
        try {
            int width = Integer.parseInt(widthField.getText());
            int height = Integer.parseInt(heightField.getText());
            OutputSettings parsed = new OutputSettings(width, height, output.background, output.fastStructureWebp);
            if (!sameOutput(output, parsed)) {
                output = parsed;
                changedWithoutFieldSync();
            }
        } catch (IllegalArgumentException ignored) {}
    }

    private void autoFit() {
        setCamera(copyCamera(camera.azimuth, camera.elevation, 1.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D));
    }

    private void resetCamera() {
        if (module == null) return;
        setCamera(module.defaultCamera());
        presetDropdown.clearSelection();
        presetNameField.setText("");
    }

    private void applyQuickView(int index) {
        if (module == null || index < 0
            || index >= module.builtInCameraPresets()
                .size())
            return;
        CameraPreset preset = module.builtInCameraPresets()
            .get(index);
        presetDropdown.clearSelection();
        presetNameField.setText("");
        setCamera(preset.camera);
        status = I18n.format("gui.wikishot.preset_applied", preset.name);
    }

    private void applyPreset(CameraPreset preset) {
        if (preset == null) return;
        setCamera(preset.camera);
        presetNameField.setText(preset.isEditable() ? preset.name : "");
        status = I18n.format("gui.wikishot.preset_applied", preset.name);
    }

    private void savePreset() {
        if (module == null) return;
        try {
            CameraPreset saved = presetStore.create(module.descriptor().id, presetNameField.getText(), camera);
            reloadPresets(saved.id);
            presetNameField.setText(saved.name);
            status = I18n.format("gui.wikishot.preset_saved", saved.name);
        } catch (Exception failure) {
            status = summarize(failure);
            WikiShot.LOG.warn("Failed to save camera preset", failure);
        }
    }

    private void updatePreset() {
        CameraPreset selected = presetDropdown.selected();
        if (selected == null || !selected.isEditable()) return;
        try {
            CameraPreset updated = presetStore.update(selected, presetNameField.getText(), camera);
            reloadPresets(updated.id);
            presetNameField.setText(updated.name);
            status = I18n.format("gui.wikishot.preset_updated", updated.name);
        } catch (Exception failure) {
            status = summarize(failure);
            WikiShot.LOG.warn("Failed to update camera preset", failure);
        }
    }

    private void deletePreset() {
        CameraPreset selected = presetDropdown.selected();
        if (selected == null || !selected.isEditable()) return;
        if (!deleteArmed) {
            deleteArmed = true;
            status = I18n.format("gui.wikishot.preset_delete_confirm");
            return;
        }
        try {
            String name = selected.name;
            presetStore.delete(selected);
            reloadPresets(null);
            presetNameField.setText("");
            deleteArmed = false;
            status = I18n.format("gui.wikishot.preset_deleted", name);
        } catch (IOException failure) {
            status = summarize(failure);
            WikiShot.LOG.warn("Failed to delete camera preset", failure);
        }
    }

    private void cycleSize() {
        int next = SIZE_PRESETS[0];
        for (int index = 0; index < SIZE_PRESETS.length; index++) {
            if (output.width == SIZE_PRESETS[index] && output.height == SIZE_PRESETS[index]) {
                next = SIZE_PRESETS[(index + 1) % SIZE_PRESETS.length];
                break;
            }
        }
        output = new OutputSettings(next, next, output.background, output.fastStructureWebp);
        syncFields();
        changedWithoutFieldSync();
    }

    private void setCamera(CameraInteractionState value) {
        if (sameCamera(camera, value)) return;
        camera = value;
        syncCameraFields();
        changedWithoutFieldSync();
    }

    private CameraInteractionState copyCamera(float azimuth, float elevation, double scale, double targetX,
        double targetY, double targetZ) {
        return copyCamera(
            azimuth,
            elevation,
            scale,
            targetX,
            targetY,
            targetZ,
            camera.screenOffsetX,
            camera.screenOffsetY);
    }

    private CameraInteractionState copyCamera(float azimuth, float elevation, double scale, double targetX,
        double targetY, double targetZ, double screenX, double screenY) {
        return new CameraInteractionState(
            CameraState.Projection.ORTHOGRAPHIC,
            azimuth,
            elevation,
            camera.roll,
            scale,
            camera.perspectiveDistanceScale,
            camera.fieldOfView,
            targetX,
            targetY,
            targetZ,
            screenX,
            screenY);
    }

    private void reloadPresets(String preferredId) {
        List<CameraPreset> values = new ArrayList<>(presetStore.presetsFor(module.descriptor().id));
        presetDropdown.setPresets(values, preferredId == null ? "" : preferredId);
    }

    private boolean isPresetModified() {
        CameraPreset selected = presetDropdown.selected();
        return selected != null && !sameCamera(selected.camera, camera);
    }

    private void changed() {
        syncFields();
        changedWithoutFieldSync();
    }

    private void changedWithoutFieldSync() {
        revision++;
        status = "";
    }

    private void syncFields() {
        syncCameraFields();
        widthField.setText(Integer.toString(output.width));
        heightField.setText(Integer.toString(output.height));
        syncBackgroundFields();
    }

    /** Mirrors the output background into both halves of the control: the hex field and the dropdown. */
    private void syncBackgroundFields() {
        BackgroundSettings background = output.background;
        colorField
            .setText(String.format(Locale.ROOT, "%02X%02X%02X", background.red, background.green, background.blue));
        backgroundDropdown.setCustoms(backgroundStore.colors());
        backgroundDropdown.showBackground(background.red, background.green, background.blue, background.transparent);
    }

    private void syncCameraFields() {
        azimuthField.setText(decimal(camera.azimuth));
        elevationField.setText(decimal(camera.elevation));
        scaleField.setText(String.format(Locale.ROOT, "%.2f", camera.orthographicScale));
    }

    private static String decimal(float value) {
        return value == (int) value ? Integer.toString((int) value) : String.format(Locale.ROOT, "%.1f", value);
    }

    private static float normalize(float value) {
        float normalized = value % 360.0F;
        if (normalized > 180.0F) normalized -= 360.0F;
        if (normalized <= -180.0F) normalized += 360.0F;
        return normalized;
    }

    private static float clamp(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static boolean sameCamera(CameraInteractionState left, CameraInteractionState right) {
        return left.projection == right.projection && Float.compare(left.azimuth, right.azimuth) == 0
            && Float.compare(left.elevation, right.elevation) == 0
            && Float.compare(left.roll, right.roll) == 0
            && Double.compare(left.orthographicScale, right.orthographicScale) == 0
            && Double.compare(left.perspectiveDistanceScale, right.perspectiveDistanceScale) == 0
            && Float.compare(left.fieldOfView, right.fieldOfView) == 0
            && Double.compare(left.targetOffsetX, right.targetOffsetX) == 0
            && Double.compare(left.targetOffsetY, right.targetOffsetY) == 0
            && Double.compare(left.targetOffsetZ, right.targetOffsetZ) == 0
            && Double.compare(left.screenOffsetX, right.screenOffsetX) == 0
            && Double.compare(left.screenOffsetY, right.screenOffsetY) == 0;
    }

    private static boolean sameOutput(OutputSettings left, OutputSettings right) {
        return left.width == right.width && left.height == right.height
            && left.background.red == right.background.red
            && left.background.green == right.background.green
            && left.background.blue == right.background.blue
            && left.background.transparent == right.background.transparent;
    }

    private static boolean contains(int x, int y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private static String summarize(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.trim()
            .isEmpty() ? failure.getClass()
                .getSimpleName() : message.trim();
    }
}

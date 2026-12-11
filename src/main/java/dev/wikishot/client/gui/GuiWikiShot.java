package dev.wikishot.client.gui;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import dev.wikishot.WikiShot;
import dev.wikishot.client.export.BatchDumpService;
import dev.wikishot.client.export.BatchExportController;
import dev.wikishot.client.export.BatchExportJob;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.ModuleActionResult;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderModuleRegistry;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameters;

public final class GuiWikiShot extends GuiScreen {

    private static final int BUTTON_MODULE = 1;
    private static final int BUTTON_CLOSE = 2;
    private static final int BUTTON_RETRY = 3;
    private static final int BUTTON_QUEUE = 4;
    private static final int BUTTON_DEBUG = 5;
    private static final int BUTTON_OPEN_FOLDER = 6;
    private static final int MARGIN = 12;
    private static final int HEADER_HEIGHT = 34;
    private static final int FOOTER_HEIGHT = 42;
    private static final int LEFT_PANEL_WIDTH = 218;
    private static final int CONTROL_HEIGHT = 156;
    /** Space between the camera column and the subject parameter column inside the bottom control area. */
    private static final int CONTROL_GAP = 8;
    /** Floor for the parameter column, so a slider is always wide enough to grab and to hover. */
    private static final int PARAMETER_MINIMUM_WIDTH = 170;
    /** Room kept above the first parameter row for its header line. */
    private static final int PARAMETER_HEADER_HEIGHT = 10;

    private final RenderModuleRegistry registry;
    private final GuiPreviewController previewController = new GuiPreviewController();
    private final GuiParameterPanel parameterPanel;
    private final GuiBatchPanel batchPanel;
    private final GuiPreferencesStore preferences;
    private final GuiDebugPanel debugPanel;
    private final GuiModuleActionPanel moduleActionPanel;
    private final GuiSubjectParameterPanel subjectParameterPanel;
    private final Deque<Runnable> pendingExports = new ArrayDeque<>();
    private GuiModuleDropdown moduleDropdown;
    private GuiSubjectBrowser subjectBrowser;
    private GuiPreviewPanel previewPanel;
    private GuiButton retryButton;
    private GuiButton queueButton;
    private GuiButton debugButton;
    private GuiButton openFolderButton;
    private RenderModule catalogModule;
    private int panelLeft;
    private int panelTop;
    private int panelRight;
    private int panelBottom;
    private int previewLeft;
    private int previewTop;
    private int previewRight;
    private int previewBottom;
    private int subjectTop;
    private int subjectRight;
    private int subjectBottom;
    /** X of the divider between the camera column and the subject parameter column; -1 before the first layout. */
    private int controlSplitX = -1;
    private boolean cameraDragging;
    /** Drag mode is latched on mouse-down so releasing Shift halfway through a drag cannot turn a pan into a spin. */
    private boolean cameraPanning;
    private int lastCameraMouseX;
    private int lastCameraMouseY;
    private boolean debugOpen;
    private GuiViewport viewport;
    private boolean fittedViewport;

    public GuiWikiShot(RenderModuleRegistry registry) {
        if (registry == null) throw new IllegalArgumentException("Module registry is required");
        this.registry = registry;
        parameterPanel = new GuiParameterPanel(Minecraft.getMinecraft());
        batchPanel = new GuiBatchPanel(Minecraft.getMinecraft());
        preferences = new GuiPreferencesStore(Minecraft.getMinecraft().mcDataDir);
        debugPanel = new GuiDebugPanel(Minecraft.getMinecraft());
        moduleActionPanel = new GuiModuleActionPanel(Minecraft.getMinecraft());
        subjectParameterPanel = new GuiSubjectParameterPanel(Minecraft.getMinecraft());
        debugOpen = preferences.debugOpen();
        parameterPanel.setImageFormat(ExportFormat.imageFormat(preferences.imageFormat()));
        if (preferences.fastStructureWebp() != null)
            parameterPanel.setFastStructureWebp(preferences.fastStructureWebp());
    }

    @Override
    public void setWorldAndResolution(Minecraft minecraft, int guiWidth, int guiHeight) {
        viewport = GuiViewport.fit(guiWidth, guiHeight, minecraft.displayWidth, minecraft.displayHeight);
        fittedViewport = viewport.width != guiWidth || viewport.height != guiHeight;
        super.setWorldAndResolution(minecraft, viewport.width, viewport.height);
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int panelWidth = Math.min(1150, width - MARGIN * 2);
        int panelHeight = Math.min(520, height - MARGIN * 2);
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;
        panelRight = panelLeft + panelWidth;
        panelBottom = panelTop + panelHeight;

        moduleDropdown = new GuiModuleDropdown(
            BUTTON_MODULE,
            panelLeft + 108,
            panelTop + 7,
            Math.min(230, panelWidth - 210),
            registry.modules());
        moduleDropdown.selectById(preferences.lastModuleId());
        buttonList.add(moduleDropdown);
        openFolderButton = new GuiButton(
            BUTTON_OPEN_FOLDER,
            panelRight - 296,
            panelTop + 7,
            76,
            20,
            I18n.format("gui.wikishot.open_folder"));
        openFolderButton.visible = false;
        buttonList.add(openFolderButton);
        debugButton = new GuiButton(
            BUTTON_DEBUG,
            panelRight - 214,
            panelTop + 7,
            54,
            20,
            I18n.format("gui.wikishot.debug"));
        buttonList.add(debugButton);
        queueButton = new GuiButton(BUTTON_QUEUE, panelRight - 154, panelTop + 7, 72, 20, "");
        buttonList.add(queueButton);
        buttonList
            .add(new GuiButton(BUTTON_CLOSE, panelRight - 76, panelTop + 7, 64, 20, I18n.format("gui.wikishot.close")));

        int contentTop = panelTop + HEADER_HEIGHT + 8;
        int contentBottom = panelBottom - FOOTER_HEIGHT - 8;
        int dividerX = Math.min(panelLeft + LEFT_PANEL_WIDTH, panelRight - 400);
        int controlsTop = contentBottom - CONTROL_HEIGHT;
        subjectTop = contentTop;
        subjectRight = dividerX - 4;
        subjectBottom = contentBottom;
        moduleActionPanel.setBounds(panelLeft + 8, contentTop, subjectRight);
        moduleActionPanel.installButtons(buttonList);
        subjectParameterPanel.installButtons(buttonList);
        subjectBrowser = new GuiSubjectBrowser(mc);
        layoutLeftColumn();
        previewLeft = dividerX + 4;
        previewTop = contentTop;
        previewRight = panelRight - 8;
        previewBottom = controlsTop - 4;
        previewPanel = new GuiPreviewPanel(mc);
        previewPanel.setBounds(previewLeft, previewTop, previewRight, previewBottom);
        debugPanel.setBounds(Math.max(previewLeft, previewRight - 360), previewTop, previewRight, previewBottom);
        retryButton = new GuiButton(
            BUTTON_RETRY,
            previewLeft + (previewRight - previewLeft - 90) / 2,
            previewBottom - 28,
            90,
            20,
            I18n.format("gui.wikishot.preview_retry"));
        retryButton.visible = false;
        buttonList.add(retryButton);
        layoutControlArea(controlsTop, previewLeft, previewRight);
        batchPanel.setBounds(panelRight - 250, panelTop + HEADER_HEIGHT, panelRight, panelBottom);
        batchPanel.installButtons(buttonList);
        loadCatalog(moduleDropdown.selected());
        Keyboard.enableRepeatEvents(true);
    }

    /**
     * Splits the bottom control area into a camera/output column on the left and a subject parameter column on the
     * right.
     *
     * <p>
     * The camera column keeps its own width so its rows never reflow, and the parameter column takes the remainder.
     * When the window is too narrow for both the camera column keeps priority down to its minimum width and the slider
     * column is squeezed, which is the ordering the user asked for: the camera controls stay complete, and the sliders
     * lose width before anything loses its click target.
     * </p>
     */
    private void layoutControlArea(int controlsTop, int previewLeft, int previewRight) {
        int controlLeft = previewLeft + 8;
        int controlRight = previewRight - 8;
        int controlWidth = Math.max(0, controlRight - controlLeft);
        int cameraWidth = Math
            .min(GuiParameterPanel.PREFERRED_WIDTH, controlWidth - CONTROL_GAP - PARAMETER_MINIMUM_WIDTH);
        if (cameraWidth < GuiParameterPanel.MINIMUM_WIDTH) {
            // Not enough room for both columns side by side: keep the camera column usable and give the sliders the
            // remainder instead of letting the two overlap.
            cameraWidth = Math.min(GuiParameterPanel.MINIMUM_WIDTH, Math.max(0, controlWidth - CONTROL_GAP - 40));
        }
        int cameraRight = controlLeft + cameraWidth;
        parameterPanel.setBounds(controlLeft, controlsTop + 4, cameraRight);
        parameterPanel.installButtons(buttonList);
        controlSplitX = cameraRight + CONTROL_GAP / 2;
        int parameterLeft = cameraRight + CONTROL_GAP;
        subjectParameterPanel.setBounds(
            parameterLeft,
            controlsTop + 4 + PARAMETER_HEADER_HEIGHT,
            Math.max(parameterLeft + 40, controlRight));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (!fittedViewport) {
            drawContents(mouseX, mouseY, partialTicks);
            return;
        }
        // Minecraft passes the hover point in global GUI units. Clicks, drags and the wheel use this screen's size.
        int x = viewport.mouseX(Mouse.getX(), mc.displayWidth);
        int y = viewport.mouseY(Mouse.getY(), mc.displayHeight);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        try {
            GL11.glLoadIdentity();
            GL11.glOrtho(0, width, height, 0, 1000, 3000);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            drawContents(x, y, partialTicks);
        } finally {
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
        }
    }

    private void drawContents(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawRect(panelLeft, panelTop, panelRight, panelBottom, 0xE0101010);
        drawRect(panelLeft, panelTop, panelRight, panelTop + HEADER_HEIGHT, 0xFF242424);
        drawRect(panelLeft, panelBottom - FOOTER_HEIGHT, panelRight, panelBottom, 0xFF242424);

        fontRendererObj
            .drawStringWithShadow(I18n.format("gui.wikishot.title"), panelLeft + 12, panelTop + 13, 0xFFFFFF);
        fontRendererObj.drawString(I18n.format("gui.wikishot.module"), panelLeft + 68, panelTop + 13, 0xC8C8C8);

        int contentTop = panelTop + HEADER_HEIGHT + 8;
        int contentBottom = panelBottom - FOOTER_HEIGHT - 8;
        int dividerX = previewLeft - 4;
        drawRect(panelLeft + 8, contentTop, dividerX - 4, contentBottom, 0xAA181818);
        drawRect(previewLeft, contentTop, previewRight, contentBottom, 0xAA181818);
        drawRect(previewLeft, previewBottom + 4, previewRight, contentBottom, 0xDD202020);
        // The divider that marks where the camera column ends and the parameter column begins is only drawn when
        // there is something to separate: an empty right half stays empty instead of showing an empty frame.
        if (subjectParameterPanel.height() > 0 && controlSplitX > 0) {
            drawRect(controlSplitX, previewBottom + 4, controlSplitX + 1, contentBottom, 0x40FFFFFF);
        }

        subjectBrowser.draw(mouseX, mouseY);
        RenderModule module = moduleDropdown.selected();
        boolean panelsVisible = !moduleDropdown.isExpanded() && !batchPanel.isExpanded();
        moduleActionPanel.setVisible(panelsVisible);
        parameterPanel.setModule(module);
        CameraInteractionState camera = parameterPanel.camera();
        RenderSubjectDescriptor subject = subjectBrowser.selected();
        // The parameter column is anchored in the control area, so a different number of parameters no longer moves
        // anything else on screen.
        subjectParameterPanel.setSubject(module, subject);
        subjectParameterPanel.setVisible(panelsVisible);
        subjectParameterPanel.draw();
        preferences.observe(module.descriptor().id, subject == null ? "" : subject.id);
        previewController
            .synchronize(module, subject, camera, parameterPanel.output(), parameterPanel.revision(), !cameraDragging);
        previewController.renderPending();
        previewPanel.draw(previewController);
        parameterPanel.draw();
        if (debugOpen && !batchPanel.isExpanded()) debugPanel.draw(module, subject, camera, previewController);
        queueButton.displayString = I18n.format("gui.wikishot.batch.badge", BatchExportController.INSTANCE.size());
        debugButton.displayString = debugOpen ? I18n.format("gui.wikishot.debug_close")
            : I18n.format("gui.wikishot.debug");
        openFolderButton.visible = previewController.lastExportOutput() != null;
        parameterPanel.setButtonsVisible(!batchPanel.isExpanded());
        retryButton.visible = previewController.state() == GuiPreviewController.State.ERROR && !batchPanel.isExpanded();
        String subjectName = subject == null ? I18n.format("gui.wikishot.no_selection") : subject.displayName();
        String status = I18n.format(
            "gui.wikishot.status_live",
            module.descriptor().displayName,
            subjectName,
            format(camera.azimuth),
            format(camera.elevation),
            String.format(Locale.ROOT, "%.2f", camera.orthographicScale),
            parameterPanel.output().width,
            parameterPanel.output().height);
        if (camera.screenOffsetX != 0.0D || camera.screenOffsetY != 0.0D) {
            status += " | " + I18n.format(
                "gui.wikishot.pan_status",
                Long.valueOf(Math.round(camera.screenOffsetX * parameterPanel.output().width)),
                Long.valueOf(Math.round(camera.screenOffsetY * parameterPanel.output().height)));
        }
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(status, panelRight - panelLeft - 24),
            panelLeft + 12,
            panelBottom - 25,
            0xD0D0D0);

        batchPanel.draw(mouseX, mouseY);
        super.drawScreen(mouseX, mouseY, partialTicks);
        List<String> tooltip = tooltip(mouseX, mouseY);
        if (!tooltip.isEmpty()) drawHoveringText(tooltip, mouseX, mouseY, fontRendererObj);
        while (!pendingExports.isEmpty()) pendingExports.removeFirst()
            .run();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        RenderModule module = moduleDropdown.selected();
        if (catalogModule != module) loadCatalog(module);
        if (button.id == BUTTON_MODULE) {
            moduleDropdown.toggle();
        } else if (button.id == BUTTON_QUEUE) {
            batchPanel.toggle();
        } else if (button.id == BUTTON_DEBUG) {
            debugOpen = !debugOpen;
            preferences.setDebugOpen(debugOpen);
        } else if (button.id == BUTTON_OPEN_FOLDER) {
            openExportFolder();
        } else if (button.id == BUTTON_CLOSE) {
            mc.displayGuiScreen(null);
        } else if (button.id == BUTTON_RETRY) {
            previewController.retry();
        } else if (handleModuleAction(button)) {
            return;
        } else if (handleSubjectParameter(button)) {
            return;
        } else if (button.id == GuiBatchPanel.BUTTON_ADD) {
            submitCurrent(module, parameterPanel.imageFormat(), true);
        } else if (button.id == GuiBatchPanel.BUTTON_ADD_FILTERED) {
            enqueueFiltered(module);
        } else if (batchPanel.actionPerformed(button)) {
            return;
        } else {
            boolean previousFastWebp = parameterPanel.output().fastStructureWebp;
            ExportFormat export = parameterPanel.actionPerformed(button);
            if (export != null) submitCurrent(module, export, isShiftKeyDown());
            preferences.setImageFormat(parameterPanel.imageFormat().extension);
            if (parameterPanel.output().fastStructureWebp != previousFastWebp)
                preferences.setFastStructureWebp(parameterPanel.output().fastStructureWebp);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && moduleDropdown.isExpanded()) {
            if (moduleDropdown.selectExpandedRow(mouseX, mouseY)) return;
            if (!moduleDropdown.containsBase(mouseX, mouseY)) moduleDropdown.collapse();
        }
        if (mouseButton == 0 && parameterPanel.isPresetExpanded()) {
            if (parameterPanel.selectExpandedPreset(mouseX, mouseY)) return;
            if (!parameterPanel.isPresetBase(mouseX, mouseY)) parameterPanel.collapsePreset();
        }
        if (mouseButton == 0 && parameterPanel.isBackgroundExpanded()) {
            // The open list is drawn above every other control, so it gets the click first; a miss closes it and drops
            // any half-confirmed deletion rather than letting the click fall through to a control underneath.
            if (parameterPanel.selectExpandedBackground(mouseX, mouseY)) return;
            if (!parameterPanel.isBackgroundBase(mouseX, mouseY)) parameterPanel.collapseBackground();
        }
        if (batchPanel.isExpanded() && batchPanel.contains(mouseX, mouseY)) {
            if (batchPanel.mouseClicked(mouseX, mouseY, mouseButton)) return;
            super.mouseClicked(mouseX, mouseY, mouseButton);
            return;
        }
        if (subjectBrowser.mouseClicked(mouseX, mouseY, mouseButton)) return;
        if (subjectParameterPanel.mouseClicked(mouseX, mouseY, mouseButton)) return;
        if (mouseButton == 0 && containsPreview(mouseX, mouseY)
            && !(debugOpen && debugPanel.contains(mouseX, mouseY))) {
            cameraDragging = true;
            cameraPanning = isShiftKeyDown();
            lastCameraMouseX = mouseX;
            lastCameraMouseY = mouseY;
            return;
        }
        parameterPanel.mouseClicked(mouseX, mouseY, mouseButton);
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int mouseButton, long timeSinceLastClick) {
        if (mouseButton == 0 && cameraDragging) {
            int deltaX = mouseX - lastCameraMouseX;
            int deltaY = mouseY - lastCameraMouseY;
            if (cameraPanning) {
                parameterPanel.pan(
                    previewPanel.horizontalPanFraction(deltaX, previewController),
                    previewPanel.verticalPanFraction(deltaY, previewController));
            } else {
                parameterPanel.rotate(deltaX, deltaY);
            }
            lastCameraMouseX = mouseX;
            lastCameraMouseY = mouseY;
            return;
        }
        if (subjectParameterPanel.mouseDragged(mouseX, mouseButton)) return;
        if (subjectBrowser.mouseDragged(mouseX, mouseY, mouseButton)) return;
        super.mouseClickMove(mouseX, mouseY, mouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseMovedOrUp(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && cameraDragging) {
            cameraDragging = false;
            cameraPanning = false;
            parameterPanel.finishCameraInteraction();
        }
        ModuleActionResult parameterResult = subjectParameterPanel.mouseReleased(mouseButton);
        if (parameterResult != null) {
            parameterPanel.showStatus(parameterResult.message);
            if (parameterResult.refreshSubjects) loadCatalog(moduleDropdown.selected());
        }
        subjectBrowser.mouseReleased(mouseButton);
        super.mouseMovedOrUp(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char typedCharacter, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (batchPanel.isExpanded()) {
                batchPanel.toggle();
                return;
            }
            if (debugOpen) {
                debugOpen = false;
                preferences.setDebugOpen(false);
                return;
            }
            mc.displayGuiScreen(null);
            return;
        }
        if (batchPanel.isExpanded()) return;
        if (parameterPanel.keyTyped(typedCharacter, keyCode)) return;
        if (subjectBrowser.keyTyped(typedCharacter, keyCode)) return;
        super.keyTyped(typedCharacter, keyCode);
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        subjectBrowser.updateCursor();
        parameterPanel.updateCursor();
        if (catalogModule != moduleDropdown.selected()) loadCatalog(moduleDropdown.selected());
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        int mouseX = viewport.mouseX(Mouse.getEventX(), mc.displayWidth);
        int mouseY = viewport.mouseY(Mouse.getEventY(), mc.displayHeight);
        if (batchPanel.contains(mouseX, mouseY)) {
            batchPanel.scroll(mouseX, mouseY, wheel);
            return;
        }
        if (parameterPanel.scrollBackground(mouseX, mouseY, wheel)) return;
        if (parameterPanel.scrollPreset(mouseX, mouseY, wheel)) return;
        // Subject-parameter paging. Its region is the bottom-right control column, which overlaps neither the preview
        // nor the subject list, so the existing order below is unchanged.
        if (subjectParameterPanel.scroll(mouseX, mouseY, wheel)) return;
        if (containsPreview(mouseX, mouseY)) {
            parameterPanel.zoom(wheel);
            return;
        }
        subjectBrowser.scroll(mouseX, mouseY, wheel);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        pendingExports.clear();
        RenderModule module = moduleDropdown == null ? null : moduleDropdown.selected();
        RenderSubjectDescriptor subject = subjectBrowser == null ? null : subjectBrowser.selected();
        if (module != null) preferences.observe(module.descriptor().id, subject == null ? "" : subject.id);
        preferences.setDebugOpen(debugOpen);
        // Closing the GUI cancels a half-confirmed background deletion; nothing may survive into the next session.
        parameterPanel.cancelPendingBackgroundDelete();
        try {
            preferences.save();
        } catch (IOException failure) {
            WikiShot.LOG.warn("Cannot save WikiShot GUI preferences", failure);
        }
        previewController.close();
        super.onGuiClosed();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private void loadCatalog(RenderModule module) {
        catalogModule = module;
        moduleActionPanel.setModule(module);
        subjectBrowser.setFeatures(module.subjectBrowserFeatures());
        subjectBrowser.setRecentIds(preferences.recentSubjects(module.descriptor().id));
        subjectBrowser.setCatalog(module.snapshotSubjects());
        subjectBrowser.selectById(preferences.selectedSubject(module.descriptor().id));
        subjectParameterPanel.setSubject(module, subjectBrowser.selected());
        layoutLeftColumn();
        parameterPanel.setModule(module);
    }

    /**
     * Lays out the left column: the module actions on top, the subject list filling everything below them.
     *
     * <p>
     * The subject parameter panel used to live at the bottom of this column and squeezed the list from below. It now
     * sits in the bottom control area next to the camera controls, so the list keeps the whole column and no longer
     * jumps when a subject with a different number of parameters is selected.
     * </p>
     */
    private void layoutLeftColumn() {
        subjectBrowser.setBounds(panelLeft + 8, subjectTop + moduleActionPanel.height(), subjectRight, subjectBottom);
    }

    private List<String> tooltip(int mouseX, int mouseY) {
        if (batchPanel.isExpanded() || moduleDropdown.isExpanded()) return Collections.emptyList();
        List<String> moduleTooltip = moduleActionPanel.tooltip(mouseX, mouseY);
        if (!moduleTooltip.isEmpty()) return moduleTooltip;
        List<String> subjectParameterTooltip = subjectParameterPanel.tooltip(mouseX, mouseY);
        if (!subjectParameterTooltip.isEmpty()) return subjectParameterTooltip;
        if (inside(debugButton, mouseX, mouseY)) {
            return Collections.singletonList(I18n.format("gui.wikishot.debug_hint"));
        }
        if (openFolderButton.visible && inside(openFolderButton, mouseX, mouseY)) {
            File output = previewController.lastExportOutput();
            return output == null ? Collections.<String>emptyList()
                : java.util.Arrays.asList(I18n.format("gui.wikishot.open_folder_hint"), output.getAbsolutePath());
        }
        String parameterTooltip = parameterPanel.tooltip(mouseX, mouseY);
        if (!parameterTooltip.isEmpty()) return Collections.singletonList(parameterTooltip);
        if (containsPreview(mouseX, mouseY) && !(debugOpen && debugPanel.contains(mouseX, mouseY))) {
            return Collections.singletonList(I18n.format("gui.wikishot.preview_drag_hint"));
        }
        return subjectBrowser.tooltip(mouseX, mouseY);
    }

    private boolean handleModuleAction(GuiButton button) {
        ModuleActionResult result = moduleActionPanel.actionPerformed(button);
        if (result == null) return false;
        parameterPanel.showStatus(result.message);
        if (result.refreshSubjects) loadCatalog(moduleDropdown.selected());
        return true;
    }

    /**
     * Routes a subject-parameter click back to the module that declared it.
     *
     * <p>
     * A module that changed what a subject renders asks for a catalog refresh; the refreshed descriptor carries a
     * new content revision, which is what makes {@code GuiPreviewController} drop the open session and open a new
     * one. The GUI therefore never has to know that a parameter changed a structure.
     * </p>
     */
    private boolean handleSubjectParameter(GuiButton button) {
        ModuleActionResult result = subjectParameterPanel.actionPerformed(button);
        if (result == null) return false;
        parameterPanel.showStatus(result.message);
        if (result.refreshSubjects) loadCatalog(moduleDropdown.selected());
        return true;
    }

    private void openExportFolder() {
        File output = previewController.lastExportOutput();
        File directory = output == null ? null : output.getParentFile();
        if (directory == null || !directory.isDirectory()) {
            parameterPanel.showStatus(I18n.format("gui.wikishot.open_folder_missing"));
            return;
        }
        try {
            if (!Desktop.isDesktopSupported()) throw new IOException("Desktop integration is unavailable");
            Desktop.getDesktop()
                .open(directory);
            parameterPanel.showStatus(I18n.format("gui.wikishot.opened_folder", directory.getAbsolutePath()));
        } catch (Exception failure) {
            WikiShot.LOG.warn("Cannot open WikiShot export directory: {}", directory, failure);
            parameterPanel.showStatus(I18n.format("gui.wikishot.open_folder_failed", directory.getAbsolutePath()));
        }
    }

    private static boolean inside(GuiButton button, int mouseX, int mouseY) {
        return button != null && button.visible
            && mouseX >= button.xPosition
            && mouseX < button.xPosition + button.width
            && mouseY >= button.yPosition
            && mouseY < button.yPosition + button.height;
    }

    private boolean containsPreview(int mouseX, int mouseY) {
        return mouseX >= previewLeft && mouseX < previewRight && mouseY >= previewTop && mouseY < previewBottom;
    }

    private void submitCurrent(RenderModule module, ExportFormat format, boolean enqueue) {
        RenderSubjectDescriptor subject = subjectBrowser.selected();
        if (subject == null) {
            if (enqueue) batchPanel.showStatus(I18n.format("gui.wikishot.batch.select_subject"));
            return;
        }
        try {
            SubjectParameters snapshot = module.subjectParameters(subject.id);
            ExportRequest request = new ExportRequest(
                module.descriptor().id,
                subject.id,
                parameterPanel.cameraForExport(),
                parameterPanel.outputForExport(),
                snapshot.values(),
                format);
            List<ExportRequest> variants = request.variants(module);
            if (!enqueue) {
                pendingExports.addLast(
                    () -> parameterPanel.showStatus(previewController.export(module, subject, request, variants)));
                return;
            }
            List<BatchExportJob.Entry> planned = new ArrayList<>(variants.size());
            for (ExportRequest variant : variants) {
                String queueDisplayName = queueDisplayName(subject, snapshot, variant);
                if (format == ExportFormat.LIGHTNING_SCENE) queueDisplayName += " · JSON";
                planned.add(new BatchExportJob.Entry(variant, queueDisplayName));
            }
            List<BatchExportJob> jobs = BatchExportController.INSTANCE.enqueueAll(planned, BatchExportJob.Source.GUI);
            if (!jobs.isEmpty()) {
                BatchExportJob last = jobs.get(jobs.size() - 1);
                batchPanel.showStatus(I18n.format("gui.wikishot.batch.queued", last.id, last.displayName));
            }
            if (!batchPanel.isExpanded()) batchPanel.toggle();
        } catch (IllegalArgumentException | IllegalStateException failure) {
            if (enqueue) {
                batchPanel.showStatus(failure.getMessage());
                if (!batchPanel.isExpanded()) batchPanel.toggle();
            } else parameterPanel.showStatus(failure.getMessage());
        }
    }

    /** Names a job by the values it will be built with, which for one of several variants differ from the panel. */
    private static String queueDisplayName(RenderSubjectDescriptor subject, SubjectParameters snapshot,
        ExportRequest request) {
        String base = subject.displayName();
        if (snapshot == null || snapshot.isEmpty()) return base;
        StringBuilder summary = new StringBuilder();
        for (SubjectParameter definition : snapshot.definitions) {
            String requested = request.subjectParameters.get(definition.id);
            String value = requested == null ? snapshot.displayValue(definition.id)
                : definition.displayValue(requested);
            if (value == null || value.isEmpty()) continue;
            if (summary.length() > 0) summary.append(", ");
            summary.append(value);
        }
        return summary.length() == 0 ? base : base + " · " + summary;
    }

    private void enqueueFiltered(RenderModule module) {
        try {
            BatchDumpService.Result result = BatchDumpService.enqueue(
                module,
                subjectBrowser.filteredSnapshot(),
                parameterPanel.cameraForExport(),
                parameterPanel.outputForExport(),
                parameterPanel.imageFormat(),
                BatchExportJob.Source.GUI);
            batchPanel.showStatus(
                I18n.format(
                    "gui.wikishot.batch.queued_filtered",
                    result.queued,
                    result.matched,
                    result.skippedDuplicates));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            batchPanel.showStatus(failure.getMessage());
        }
    }

    private static String format(float value) {
        return value == (int) value ? Integer.toString((int) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}

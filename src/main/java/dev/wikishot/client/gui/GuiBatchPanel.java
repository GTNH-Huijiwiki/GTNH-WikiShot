package dev.wikishot.client.gui;

import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;

import dev.wikishot.client.export.BatchExportController;
import dev.wikishot.client.export.BatchExportJob;

/** Queue drawer; it owns widgets and selection, never entities or render resources. */
final class GuiBatchPanel {

    static final int BUTTON_ADD = 200;
    static final int BUTTON_RUN = 201;
    static final int BUTTON_STOP = 202;
    static final int BUTTON_RETRY = 203;
    static final int BUTTON_UP = 204;
    static final int BUTTON_DOWN = 205;
    static final int BUTTON_REMOVE = 206;
    static final int BUTTON_CLEAR_DONE = 207;
    static final int BUTTON_CLEAR_ALL = 208;
    static final int BUTTON_ADD_FILTERED = 209;
    private static final int ROW_HEIGHT = 30;

    private final Minecraft minecraft;
    private final BatchExportController queue = BatchExportController.INSTANCE;
    private final GuiButton[] buttons = { button(BUTTON_ADD, 54, "gui.wikishot.batch.add_current"),
        button(BUTTON_RUN, 54, "gui.wikishot.batch.run"), button(BUTTON_STOP, 54, "gui.wikishot.batch.stop"),
        button(BUTTON_RETRY, 54, "gui.wikishot.batch.retry"), button(BUTTON_UP, 38, "gui.wikishot.batch.up"),
        button(BUTTON_DOWN, 38, "gui.wikishot.batch.down"), button(BUTTON_REMOVE, 38, "gui.wikishot.batch.remove"),
        button(BUTTON_CLEAR_DONE, 58, "gui.wikishot.batch.clear_done"),
        button(BUTTON_CLEAR_ALL, 50, "gui.wikishot.batch.clear_all"),
        button(BUTTON_ADD_FILTERED, 118, "gui.wikishot.batch.add_filtered") };
    private boolean expanded;
    private boolean addRequested;
    private boolean addFilteredRequested;
    private int left;
    private int top;
    private int right;
    private int bottom;
    private int selectedIndex = -1;
    private int scrollRow;
    private String status = "";

    GuiBatchPanel(Minecraft minecraft) {
        this.minecraft = minecraft;
        updateButtons();
    }

    void setBounds(int left, int top, int right, int bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        layoutRow(0, 4, bottom - 48, 54);
        int secondY = bottom - 24;
        int[] widths = { 38, 38, 38, 58, 50 };
        int gap = Math.max(2, (right - left - 16 - 222) / 4);
        int x = left + 8;
        for (int index = 0; index < widths.length; index++) {
            GuiButton button = buttons[index + 4];
            button.xPosition = x;
            button.yPosition = secondY;
            x += widths[index] + gap;
        }
        buttons[9].xPosition = left + (right - left - buttons[9].width) / 2;
        buttons[9].yPosition = bottom - 72;
        clamp();
    }

    void installButtons(List<GuiButton> target) {
        for (GuiButton button : buttons) target.add(button);
    }

    void toggle() {
        expanded = !expanded;
        updateButtons();
    }

    boolean isExpanded() {
        return expanded;
    }

    boolean contains(int mouseX, int mouseY) {
        return expanded && mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
    }

    void draw(int mouseX, int mouseY) {
        updateButtons();
        if (!expanded) return;
        Gui.drawRect(left, top, right, bottom, 0xFA151515);
        Gui.drawRect(left, top, right, top + 24, 0xFF292929);
        minecraft.fontRenderer
            .drawStringWithShadow(I18n.format("gui.wikishot.batch.title"), left + 8, top + 8, 0xFFFFFF);
        String progress = I18n.format(
            "gui.wikishot.batch.progress",
            queue.succeededCount(),
            queue.size(),
            queue.waitingCount(),
            queue.failedCount());
        minecraft.fontRenderer.drawString(trim(progress), left + 8, top + 27, 0xAFC0D0);
        List<BatchExportJob> jobs = queue.snapshot();
        int end = Math.min(jobs.size(), scrollRow + visibleRows());
        for (int index = scrollRow; index < end; index++) drawJob(jobs.get(index), index, mouseX, mouseY);
        if (jobs.isEmpty()) {
            minecraft.fontRenderer.drawSplitString(
                I18n.format("gui.wikishot.batch.empty"),
                left + 10,
                listTop() + 10,
                right - left - 20,
                0xA0A0A0);
        }
        if (!status.isEmpty()) minecraft.fontRenderer.drawString(trim(status), left + 8, bottom - 61, 0xD0C090);
    }

    boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (!contains(mouseX, mouseY) || mouseButton != 0 || mouseY < listTop() || mouseY >= listBottom()) return false;
        int index = scrollRow + (mouseY - listTop()) / ROW_HEIGHT;
        if (index >= 0 && index < queue.size()) {
            selectedIndex = index;
            BatchExportJob job = queue.snapshot()
                .get(index);
            if (job.state() == BatchExportJob.State.FAILED) status = job.error();
            else if (job.output() != null) status = job.output()
                .getAbsolutePath();
            else status = "";
        }
        return true;
    }

    boolean scroll(int mouseX, int mouseY, int wheelDelta) {
        if (!contains(mouseX, mouseY) || mouseY < listTop() || mouseY >= listBottom() || wheelDelta == 0) return false;
        scrollRow += wheelDelta > 0 ? -3 : 3;
        clamp();
        return true;
    }

    boolean actionPerformed(GuiButton button) {
        if (button.id < BUTTON_ADD || button.id > BUTTON_ADD_FILTERED) return false;
        status = "";
        switch (button.id) {
            case BUTTON_ADD -> addRequested = true;
            case BUTTON_RUN -> status = key(queue.start() ? "started" : "nothing_to_run");
            case BUTTON_STOP -> status = key(queue.stop() ? "stopped" : "not_running");
            case BUTTON_RETRY -> retry();
            case BUTTON_UP -> move(-1);
            case BUTTON_DOWN -> move(1);
            case BUTTON_REMOVE -> remove();
            case BUTTON_CLEAR_DONE -> status = I18n.format("gui.wikishot.batch.cleared_done", queue.clearCompleted());
            case BUTTON_CLEAR_ALL -> clearAll();
            case BUTTON_ADD_FILTERED -> addFilteredRequested = true;
            default -> {
                return false;
            }
        }
        clamp();
        return true;
    }

    boolean consumeAddRequested() {
        boolean result = addRequested;
        addRequested = false;
        return result;
    }

    boolean consumeAddFilteredRequested() {
        boolean result = addFilteredRequested;
        addFilteredRequested = false;
        return result;
    }

    void showStatus(String message) {
        status = message == null ? "" : message;
    }

    private void drawJob(BatchExportJob job, int index, int mouseX, int mouseY) {
        int y = listTop() + (index - scrollRow) * ROW_HEIGHT;
        boolean hovered = mouseX >= left + 5 && mouseX < right - 5 && mouseY >= y && mouseY < y + ROW_HEIGHT;
        int color = index == selectedIndex ? 0xFF465A70 : hovered ? 0xFF333333 : 0xEE202020;
        Gui.drawRect(left + 5, y, right - 5, y + ROW_HEIGHT - 1, color);
        String name = (index + 1) + ". " + marker(job.state()) + " " + job.displayName;
        String details = job.request.output.width + "x"
            + job.request.output.height
            + "  "
            + angle(job.request.camera.azimuth)
            + "°/"
            + angle(job.request.camera.elevation)
            + "°";
        minecraft.fontRenderer.drawString(trim(name), left + 9, y + 5, 0xFFFFFF);
        minecraft.fontRenderer.drawString(trim(details), left + 9, y + 17, 0xA8B8C8);
    }

    private void retry() {
        int count = queue.retryFailed();
        if (count > 0) queue.start();
        status = I18n.format("gui.wikishot.batch.retried", count);
    }

    private void move(int delta) {
        if (selectedIndex >= 0 && queue.move(selectedIndex + 1, delta)) selectedIndex += delta;
    }

    private void remove() {
        if (selectedIndex >= 0 && queue.remove(selectedIndex + 1)) status = key("removed");
    }

    private void clearAll() {
        if (queue.clearAll()) {
            selectedIndex = -1;
            scrollRow = 0;
            status = key("cleared_all");
        } else status = key("stop_before_clear");
    }

    private void updateButtons() {
        for (GuiButton button : buttons) button.visible = expanded;
        boolean selected = selectedIndex >= 0 && selectedIndex < queue.size();
        buttons[1].enabled = !queue.isRunning() && queue.waitingCount() > 0;
        buttons[2].enabled = queue.isRunning();
        buttons[3].enabled = queue.failedCount() > 0;
        buttons[4].enabled = selected && selectedIndex > 0;
        buttons[5].enabled = selected && selectedIndex + 1 < queue.size();
        buttons[6].enabled = selected;
        buttons[7].enabled = queue.succeededCount() > 0;
        buttons[8].enabled = queue.size() > 0 && !queue.isRunning();
        buttons[9].enabled = queue.size() < BatchExportController.MAX_JOBS;
    }

    private void layoutRow(int start, int count, int y, int width) {
        int gap = Math.max(2, (right - left - 16 - count * width) / (count - 1));
        int x = left + 8;
        for (int index = 0; index < count; index++) {
            buttons[start + index].xPosition = x;
            buttons[start + index].yPosition = y;
            x += width + gap;
        }
    }

    private void clamp() {
        if (queue.size() == 0) selectedIndex = -1;
        else if (selectedIndex >= queue.size()) selectedIndex = queue.size() - 1;
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, queue.size() - visibleRows())));
    }

    private int listTop() {
        return top + 42;
    }

    private int listBottom() {
        return Math.max(listTop(), bottom - 92);
    }

    private int visibleRows() {
        return Math.max(0, (listBottom() - listTop()) / ROW_HEIGHT);
    }

    private String trim(String text) {
        return minecraft.fontRenderer.trimStringToWidth(text, right - left - 16);
    }

    private static GuiButton button(int id, int width, String key) {
        return new GuiButton(id, 0, 0, width, 20, I18n.format(key));
    }

    private static String key(String suffix) {
        return I18n.format("gui.wikishot.batch." + suffix);
    }

    private static String marker(BatchExportJob.State state) {
        return switch (state) {
            case WAITING -> "·";
            case RUNNING -> ">";
            case SUCCEEDED -> "✓";
            case FAILED -> "!";
        };
    }

    private static String angle(float value) {
        return value == (int) value ? Integer.toString((int) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}

package dev.wikishot.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;

import org.lwjgl.input.Keyboard;

import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectBrowserFeatures;
import dev.wikishot.client.gui.contract.SubjectCatalog;
import dev.wikishot.client.gui.contract.SubjectSearch;

/** Searchable, virtualized subject list. Only rows visible in the viewport are drawn. */
final class GuiSubjectBrowser {

    private static final int PADDING = 8;
    private static final int SEARCH_HEIGHT = 18;
    private static final int RECENT_HEIGHT = 16;
    private static final int ROW_HEIGHT = 22;

    private final Minecraft minecraft;
    private final GuiTextField searchField;
    private final List<RenderSubjectDescriptor> allEntries = new ArrayList<>();
    private final List<RenderSubjectDescriptor> filteredEntries = new ArrayList<>();
    private final List<String> recentIds = new ArrayList<>();
    private SubjectBrowserFeatures features = SubjectBrowserFeatures.RECENT_ONLY;
    private int left;
    private int top;
    private int right;
    private int bottom;
    private int listTop;
    private int scrollRow;
    private boolean draggingScrollbar;
    private int scrollbarDragOffset;
    private RenderSubjectDescriptor selected;

    GuiSubjectBrowser(Minecraft minecraft) {
        this.minecraft = minecraft;
        this.searchField = new GuiTextField(minecraft.fontRenderer, 0, 0, 1, SEARCH_HEIGHT);
        searchField.setMaxStringLength(128);
    }

    void setBounds(int left, int top, int right, int bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        listTop = features.search ? top + 16 + SEARCH_HEIGHT + 8 : top + 4;
        if (features.recentSubjects) listTop += RECENT_HEIGHT + 3;
        searchField.xPosition = left + PADDING;
        searchField.yPosition = top + 15;
        searchField.width = Math.max(20, right - left - PADDING * 2);
        searchField.height = SEARCH_HEIGHT;
        clampScroll();
    }

    void setFeatures(SubjectBrowserFeatures value) {
        features = value == null ? SubjectBrowserFeatures.RECENT_ONLY : value;
        if (!features.search) {
            searchField.setText("");
            searchField.setFocused(false);
            refilter();
        }
        setBounds(left, top, right, bottom);
    }

    void setRecentIds(List<String> values) {
        recentIds.clear();
        if (values != null) recentIds.addAll(values);
    }

    void setCatalog(SubjectCatalog catalog) {
        String selectedId = selected == null ? "" : selected.id;
        allEntries.clear();
        allEntries.addAll(catalog.entries);
        refilter();
        if (!selectedId.isEmpty()) selectById(selectedId);
        if (selected == null && !filteredEntries.isEmpty()) selected = filteredEntries.get(0);
    }

    void updateCursor() {
        if (features.search) searchField.updateCursorCounter();
    }

    void draw(int mouseX, int mouseY) {
        FontRenderer font = minecraft.fontRenderer;
        if (features.search) {
            font.drawString(I18n.format("gui.wikishot.search"), left + PADDING, top + 4, 0xC8C8C8);
            searchField.drawTextBox();
        }
        drawRecent(font, mouseX, mouseY);

        int visibleRows = visibleRows();
        int end = Math.min(filteredEntries.size(), scrollRow + visibleRows);
        for (int index = scrollRow; index < end; index++) {
            RenderSubjectDescriptor subject = filteredEntries.get(index);
            int rowY = listTop + (index - scrollRow) * ROW_HEIGHT;
            boolean hovered = contains(mouseX, mouseY, left + 4, rowY, right - 4, rowY + ROW_HEIGHT);
            int background = subject == selected ? 0xFF465A70 : hovered ? 0xFF333333 : 0xCC202020;
            Gui.drawRect(left + 4, rowY, right - 4, rowY + ROW_HEIGHT - 1, background);
            String name = font.trimStringToWidth(subject.displayName(), right - left - 20);
            String details = font.trimStringToWidth(subject.id, right - left - 20);
            font.drawString(name, left + PADDING, rowY + 3, 0xFFFFFF);
            font.drawString(details, left + PADDING, rowY + 12, 0x9FAFC0);
        }

        if (filteredEntries.isEmpty()) {
            font.drawSplitString(
                I18n.format("gui.wikishot.no_subjects"),
                left + PADDING,
                listTop + 8,
                right - left - PADDING * 2,
                0xA0A0A0);
        }
        if (features.subjectCount) {
            String count = I18n.format("gui.wikishot.subject_count", filteredEntries.size(), allEntries.size());
            font.drawString(count, left + PADDING, bottom - 11, 0x909090);
        }
        drawScrollbar();
    }

    boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 1 && containsSearch(mouseX, mouseY)) {
            searchField.setText("");
            searchField.setFocused(true);
            refilter();
            return true;
        }
        if (features.search) searchField.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton == 0 && features.recentSubjects && containsRecent(mouseX, mouseY)) {
            selectNextRecent();
            return true;
        }
        if (mouseButton != 0 || mouseY < listTop || mouseY >= listBottom()) return false;
        if (hasScrollbar() && mouseX >= right - 10 && mouseX < right) {
            int thumbTop = scrollbarThumbTop();
            int thumbHeight = scrollbarThumbHeight();
            draggingScrollbar = true;
            if (mouseY >= thumbTop && mouseY < thumbTop + thumbHeight) {
                scrollbarDragOffset = mouseY - thumbTop;
            } else {
                scrollbarDragOffset = thumbHeight / 2;
                dragScrollbarTo(mouseY);
            }
            return true;
        }
        if (mouseX < left + 4 || mouseX >= right - 4) return false;
        int index = scrollRow + (mouseY - listTop) / ROW_HEIGHT;
        if (index >= 0 && index < filteredEntries.size()) {
            select(filteredEntries.get(index));
            return true;
        }
        return false;
    }

    boolean mouseDragged(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton != 0 || !draggingScrollbar) return false;
        dragScrollbarTo(mouseY);
        return true;
    }

    void mouseReleased(int mouseButton) {
        if (mouseButton == 0) draggingScrollbar = false;
    }

    boolean keyTyped(char character, int keyCode) {
        if (features.search && keyCode == Keyboard.KEY_F
            && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) {
            searchField.setFocused(true);
            return true;
        }
        if (keyCode == Keyboard.KEY_UP) return moveSelection(-1);
        if (keyCode == Keyboard.KEY_DOWN) return moveSelection(1);
        if (keyCode == Keyboard.KEY_PRIOR) return moveSelection(-Math.max(1, visibleRows() - 1));
        if (keyCode == Keyboard.KEY_NEXT) return moveSelection(Math.max(1, visibleRows() - 1));
        if (keyCode == Keyboard.KEY_HOME) return selectIndex(0);
        if (keyCode == Keyboard.KEY_END) return selectIndex(filteredEntries.size() - 1);
        if (!features.search) return false;
        String before = searchField.getText();
        boolean handled = searchField.textboxKeyTyped(character, keyCode);
        if (!before.equals(searchField.getText())) refilter();
        return handled;
    }

    boolean scroll(int mouseX, int mouseY, int wheelDelta) {
        if (wheelDelta == 0 || !contains(mouseX, mouseY, left, listTop, right, listBottom())) return false;
        scrollRow += wheelDelta > 0 ? -3 : 3;
        clampScroll();
        return true;
    }

    RenderSubjectDescriptor selected() {
        return selected;
    }

    List<RenderSubjectDescriptor> filteredSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(filteredEntries));
    }

    List<String> recentSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(recentIds));
    }

    List<String> tooltip(int mouseX, int mouseY) {
        if (containsSearch(mouseX, mouseY)) {
            return Collections.singletonList(I18n.format("gui.wikishot.search_clear_hint"));
        }
        if (features.recentSubjects && containsRecent(mouseX, mouseY)) {
            return Collections.singletonList(I18n.format("gui.wikishot.recent_hint"));
        }
        if (mouseY < listTop || mouseY >= listBottom() || mouseX < left + 4 || mouseX >= right - 4) {
            return Collections.emptyList();
        }
        int index = scrollRow + (mouseY - listTop) / ROW_HEIGHT;
        if (index < 0 || index >= filteredEntries.size()) return Collections.emptyList();
        RenderSubjectDescriptor subject = filteredEntries.get(index);
        List<String> lines = new ArrayList<>();
        lines.add(subject.displayName());
        lines.add(subject.id);
        if (!subject.implementationClass.isEmpty()) lines.add(subject.implementationClass);
        if (!subject.englishName.isEmpty() && !subject.englishName.equals(subject.displayName())) {
            lines.add(I18n.format("gui.wikishot.subject_english", subject.englishName));
        }
        if (!subject.chineseName.isEmpty() && !subject.chineseName.equals(subject.displayName())) {
            lines.add(I18n.format("gui.wikishot.subject_chinese", subject.chineseName));
        }
        return lines;
    }

    private void refilter() {
        draggingScrollbar = false;
        filteredEntries.clear();
        String query = features.search ? searchField.getText() : "";
        for (RenderSubjectDescriptor subject : allEntries) {
            if (SubjectSearch.matches(subject, query)) filteredEntries.add(subject);
        }
        scrollRow = 0;
        if (selected != null && !filteredEntries.contains(selected)) selected = null;
        if (selected == null && !filteredEntries.isEmpty()) select(filteredEntries.get(0));
    }

    void selectById(String id) {
        for (RenderSubjectDescriptor subject : filteredEntries) {
            if (subject.id.equals(id)) {
                select(subject);
                ensureSelectedVisible();
                return;
            }
        }
    }

    private void drawRecent(FontRenderer font, int mouseX, int mouseY) {
        if (!features.recentSubjects) return;
        int recentTop = recentTop();
        boolean hovered = containsRecent(mouseX, mouseY);
        Gui.drawRect(
            left + PADDING,
            recentTop,
            right - PADDING,
            recentTop + RECENT_HEIGHT,
            hovered ? 0xFF343A4D : 0xCC242424);
        RenderSubjectDescriptor recent = firstAvailableRecent();
        String text = recent == null ? I18n.format("gui.wikishot.recent_empty")
            : I18n.format("gui.wikishot.recent", recent.displayName());
        font.drawString(
            font.trimStringToWidth(text, right - left - PADDING * 2 - 4),
            left + PADDING + 2,
            recentTop + 4,
            recent == null ? 0x777777 : 0xAFC4DA);
    }

    private void selectNextRecent() {
        if (recentIds.isEmpty()) return;
        List<String> order = new ArrayList<>(recentIds);
        int current = selected == null ? -1 : recentIds.indexOf(selected.id);
        for (int step = 1; step <= recentIds.size(); step++) {
            int selectedIndex = (current + step + recentIds.size()) % recentIds.size();
            String id = recentIds.get(selectedIndex);
            RenderSubjectDescriptor candidate = findById(id);
            if (candidate != null && filteredEntries.contains(candidate)) {
                select(candidate);
                recentIds.clear();
                for (int index = selectedIndex; index < order.size(); index++) recentIds.add(order.get(index));
                for (int index = 0; index < selectedIndex; index++) recentIds.add(order.get(index));
                ensureSelectedVisible();
                return;
            }
        }
    }

    private RenderSubjectDescriptor firstAvailableRecent() {
        for (String id : recentIds) {
            RenderSubjectDescriptor candidate = findById(id);
            if (candidate != null) return candidate;
        }
        return null;
    }

    private RenderSubjectDescriptor findById(String id) {
        for (RenderSubjectDescriptor subject : allEntries) {
            if (subject.id.equals(id)) return subject;
        }
        return null;
    }

    private boolean moveSelection(int delta) {
        if (filteredEntries.isEmpty()) return true;
        int current = selected == null ? -1 : filteredEntries.indexOf(selected);
        return selectIndex(Math.max(0, Math.min(filteredEntries.size() - 1, current + delta)));
    }

    private boolean selectIndex(int index) {
        if (index < 0 || index >= filteredEntries.size()) return true;
        select(filteredEntries.get(index));
        ensureSelectedVisible();
        return true;
    }

    private void select(RenderSubjectDescriptor subject) {
        selected = subject;
        if (!features.recentSubjects || subject == null) return;
        recentIds.remove(subject.id);
        recentIds.add(0, subject.id);
        while (recentIds.size() > 12) recentIds.remove(recentIds.size() - 1);
    }

    private void ensureSelectedVisible() {
        int index = filteredEntries.indexOf(selected);
        if (index < 0) return;
        if (index < scrollRow) scrollRow = index;
        else if (index >= scrollRow + visibleRows()) scrollRow = index - visibleRows() + 1;
        clampScroll();
    }

    private boolean containsSearch(int mouseX, int mouseY) {
        return features.search && contains(
            mouseX,
            mouseY,
            searchField.xPosition,
            searchField.yPosition,
            searchField.xPosition + searchField.width,
            searchField.yPosition + searchField.height);
    }

    private boolean containsRecent(int mouseX, int mouseY) {
        int recentTop = recentTop();
        return contains(mouseX, mouseY, left + PADDING, recentTop, right - PADDING, recentTop + RECENT_HEIGHT);
    }

    private int recentTop() {
        return features.search ? searchField.yPosition + SEARCH_HEIGHT + 3 : top + 4;
    }

    private void drawScrollbar() {
        if (!hasScrollbar()) return;
        int thumbTop = scrollbarThumbTop();
        int thumbHeight = scrollbarThumbHeight();
        Gui.drawRect(right - 7, listTop, right - 1, listBottom(), 0xFF303030);
        Gui.drawRect(right - 8, thumbTop, right, thumbTop + thumbHeight, draggingScrollbar ? 0xFFC0C0C0 : 0xFF8A8A8A);
    }

    private void dragScrollbarTo(int mouseY) {
        int available = listBottom() - listTop - scrollbarThumbHeight();
        int maxScroll = filteredEntries.size() - visibleRows();
        if (available <= 0 || maxScroll <= 0) return;
        int thumbTop = Math.max(listTop, Math.min(mouseY - scrollbarDragOffset, listTop + available));
        scrollRow = Math.round((thumbTop - listTop) * (float) maxScroll / available);
        clampScroll();
    }

    private boolean hasScrollbar() {
        return visibleRows() > 0 && filteredEntries.size() > visibleRows();
    }

    private int scrollbarThumbHeight() {
        int trackHeight = listBottom() - listTop;
        return Math.max(12, trackHeight * visibleRows() / filteredEntries.size());
    }

    private int scrollbarThumbTop() {
        int maxScroll = filteredEntries.size() - visibleRows();
        int travel = listBottom() - listTop - scrollbarThumbHeight();
        return listTop + travel * scrollRow / maxScroll;
    }

    private void clampScroll() {
        int max = Math.max(0, filteredEntries.size() - visibleRows());
        scrollRow = Math.max(0, Math.min(scrollRow, max));
    }

    private int visibleRows() {
        return Math.max(0, (listBottom() - listTop()) / ROW_HEIGHT);
    }

    private int listTop() {
        return listTop;
    }

    private int listBottom() {
        return Math.max(listTop, bottom - (features.subjectCount ? 15 : 0));
    }

    private static boolean contains(int x, int y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

}

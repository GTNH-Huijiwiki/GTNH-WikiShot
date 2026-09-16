package dev.wikishot.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;

import dev.wikishot.client.gui.contract.BackgroundColorPreset;
import dev.wikishot.client.gui.contract.BackgroundSettings;

/**
 * Output background selector: the three built-in backgrounds followed by the user's saved custom colours.
 *
 * <p>
 * This is deliberately not a {@link GuiPresetDropdown}. A camera preset is only a name, while a background row also
 * has to show the colour it stands for and offer an inline delete, so rows carry a swatch and - for custom colours
 * only - a delete glyph. Transparent, black and white always exist and can never be removed.
 * </p>
 *
 * <p>
 * The expanded list opens upwards because the control sits on the last row of the bottom control area. The host
 * resolves a click into a {@link RowHit} and then applies it: this class never touches the output settings and never
 * writes the colour file, so the two-step delete confirmation stays a decision of the parameter panel.
 * </p>
 */
final class GuiBackgroundDropdown extends GuiButton {

    /** Rows drawn at once. Everything past this is reachable with the wheel, nothing is dropped. */
    static final int MAX_VISIBLE_ROWS = 5;
    private static final int ROW_HEIGHT = 20;
    private static final int SWATCH_SIZE = 10;
    private static final int SWATCH_X = 3;
    /** The right-hand strip of a custom row that deletes it. */
    private static final int DELETE_ZONE_WIDTH = 15;
    private static final int BORDER = 0xFF101010;

    /** The backgrounds that always exist. Their RGB values are the contract of {@link BackgroundSettings}. */
    enum BuiltIn {

        TRANSPARENT(0, 0, 0, true, "gui.wikishot.background.transparent"),
        BLACK(0, 0, 0, false, "gui.wikishot.background.black"),
        WHITE(255, 255, 255, false, "gui.wikishot.background.white");

        final int red;
        final int green;
        final int blue;
        final boolean transparent;
        private final String translationKey;

        BuiltIn(int red, int green, int blue, boolean transparent, String translationKey) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.transparent = transparent;
            this.translationKey = translationKey;
        }

        String label() {
            return I18n.format(translationKey);
        }

        BackgroundSettings background() {
            return new BackgroundSettings(red, green, blue, transparent);
        }

        String hex() {
            return String.format(Locale.ROOT, "%02X%02X%02X", red, green, blue);
        }
    }

    /** Which part of an expanded row a click landed on. */
    enum Zone {
        ROW,
        DELETE
    }

    /** A resolved click inside the expanded list; exactly one of {@code preset} and {@code builtIn} is set. */
    static final class RowHit {

        final BuiltIn builtIn;
        final BackgroundColorPreset preset;
        final Zone zone;

        private RowHit(BuiltIn builtIn, BackgroundColorPreset preset, Zone zone) {
            this.builtIn = builtIn;
            this.preset = preset;
            this.zone = zone;
        }

        boolean custom() {
            return preset != null;
        }
    }

    /** One drawn row: either a built-in background or a saved colour. */
    private static final class Item {

        final BuiltIn builtIn;
        final BackgroundColorPreset preset;

        Item(BuiltIn builtIn, BackgroundColorPreset preset) {
            this.builtIn = builtIn;
            this.preset = preset;
        }

        boolean custom() {
            return preset != null;
        }

        String id() {
            return preset == null ? "" : preset.id;
        }

        int red() {
            return custom() ? preset.red : builtIn.red;
        }

        int green() {
            return custom() ? preset.green : builtIn.green;
        }

        int blue() {
            return custom() ? preset.blue : builtIn.blue;
        }

        boolean transparent() {
            return !custom() && builtIn.transparent;
        }

        String hex() {
            return custom() ? preset.hex() : builtIn.hex();
        }

        /** Transparent has no meaningful hex, so it shows its name alone. */
        String label() {
            if (custom()) return preset.name + " #" + preset.hex();
            return builtIn.transparent ? builtIn.label() : builtIn.label() + " #" + builtIn.hex();
        }
    }

    private final List<BackgroundColorPreset> customs = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();
    private boolean expanded;
    private int scrollOffset;
    private String armedDeleteId = "";
    private int currentRed;
    private int currentGreen;
    private int currentBlue;
    private boolean currentTransparent = true;
    private BuiltIn selectedBuiltIn = BuiltIn.TRANSPARENT;
    private BackgroundColorPreset selectedCustom;

    GuiBackgroundDropdown(int id, int x, int y, int width) {
        super(id, x, y, width, 20, "");
    }

    /** Replaces the custom colour list, keeping the scroll position and the armed delete consistent with it. */
    void setCustoms(List<BackgroundColorPreset> values) {
        customs.clear();
        customs.addAll(values);
        items.clear();
        for (BuiltIn builtIn : BuiltIn.values()) items.add(new Item(builtIn, null));
        for (BackgroundColorPreset preset : customs) items.add(new Item(null, preset));
        if (!armedDeleteId.isEmpty() && findCustom(armedDeleteId) == null) armedDeleteId = "";
        if (selectedCustom != null && findCustom(selectedCustom.id) == null) selectedCustom = null;
        clampScroll();
    }

    /**
     * Points the control at what the output actually uses.
     *
     * <p>
     * The selection is derived from the real background instead of being stored separately, so the dropdown can never
     * show a colour the export would not use.
     * </p>
     */
    void showBackground(int red, int green, int blue, boolean transparent) {
        currentRed = red;
        currentGreen = green;
        currentBlue = blue;
        currentTransparent = transparent;
        selectedBuiltIn = null;
        selectedCustom = null;
        if (transparent) {
            selectedBuiltIn = BuiltIn.TRANSPARENT;
        } else {
            for (BuiltIn candidate : BuiltIn.values()) {
                if (!candidate.transparent && candidate.red == red
                    && candidate.green == green
                    && candidate.blue == blue) {
                    selectedBuiltIn = candidate;
                    break;
                }
            }
            if (selectedBuiltIn == null) selectedCustom = findCustom(red, green, blue);
        }
        scrollSelectionIntoView();
    }

    void setArmedDelete(String id) {
        armedDeleteId = id == null ? "" : id;
    }

    @Override
    public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
        super.drawButton(minecraft, mouseX, mouseY);
        if (!visible) return;
        drawSwatch(
            xPosition + SWATCH_X,
            yPosition + 5,
            SWATCH_SIZE,
            currentTransparent,
            currentRed,
            currentGreen,
            currentBlue);
        String label = trim(minecraft, currentLabel(), width - SWATCH_X - SWATCH_SIZE - 7);
        minecraft.fontRenderer
            .drawStringWithShadow(label, xPosition + SWATCH_X + SWATCH_SIZE + 4, yPosition + 6, 0xFFFFFF);
        if (expanded) drawExpanded(minecraft, mouseX, mouseY);
    }

    void toggle() {
        expanded = !expanded && !items.isEmpty();
    }

    void collapse() {
        expanded = false;
    }

    boolean isExpanded() {
        return expanded;
    }

    boolean containsBase(int mouseX, int mouseY) {
        return mouseX >= xPosition && mouseX < xPosition + width && mouseY >= yPosition && mouseY < yPosition + height;
    }

    /**
     * Resolves a click inside the expanded list.
     *
     * @return the hit, or null when the click is not on an open row, so the host can decide what else to do with it
     */
    RowHit hitTest(int mouseX, int mouseY) {
        if (!expanded || items.isEmpty()) return null;
        if (mouseX < xPosition || mouseX >= xPosition + width) return null;
        int visibleRows = visibleRows();
        if (mouseY < yPosition - visibleRows * ROW_HEIGHT || mouseY >= yPosition) return null;
        int row = (yPosition - mouseY - 1) / ROW_HEIGHT;
        if (row < 0 || row >= visibleRows) return null;
        Item item = items.get(scrollOffset + row);
        Zone zone = item.custom() && mouseX >= xPosition + width - DELETE_ZONE_WIDTH ? Zone.DELETE : Zone.ROW;
        return new RowHit(item.builtIn, item.preset, zone);
    }

    /** Wheel input over the open list; returns true when the list consumed it. */
    boolean scroll(int mouseX, int mouseY, int wheelDelta) {
        if (!expanded || wheelDelta == 0) return false;
        int menuTop = yPosition - visibleRows() * ROW_HEIGHT;
        if (mouseX < xPosition || mouseX >= xPosition + width || mouseY < menuTop || mouseY >= yPosition) return false;
        scrollOffset += wheelDelta > 0 ? -1 : 1;
        clampScroll();
        return true;
    }

    /** The colour the control currently shows, name first and hex second. */
    private String currentLabel() {
        if (selectedCustom != null) return selectedCustom.name + " #" + selectedCustom.hex();
        if (selectedBuiltIn != null) return selectedBuiltIn.label();
        return "#" + String.format(Locale.ROOT, "%02X%02X%02X", currentRed, currentGreen, currentBlue);
    }

    private void drawExpanded(Minecraft minecraft, int mouseX, int mouseY) {
        int visibleRows = visibleRows();
        for (int row = 0; row < visibleRows; row++) {
            int rowY = yPosition - (row + 1) * ROW_HEIGHT;
            Item item = items.get(scrollOffset + row);
            boolean armed = item.custom() && item.id()
                .equals(armedDeleteId);
            boolean hovered = mouseX >= xPosition && mouseX < xPosition + width
                && mouseY >= rowY
                && mouseY < rowY + ROW_HEIGHT;
            int fill = armed ? 0xFF5A3030 : hovered ? 0xFF5A5A5A : 0xFF303030;
            Gui.drawRect(xPosition, rowY, xPosition + width, rowY + ROW_HEIGHT, fill);
            Gui.drawRect(xPosition, rowY + ROW_HEIGHT - 1, xPosition + width, rowY + ROW_HEIGHT, BORDER);
            drawSwatch(
                xPosition + SWATCH_X,
                rowY + 5,
                SWATCH_SIZE,
                item.transparent(),
                item.red(),
                item.green(),
                item.blue());
            int textLeft = xPosition + SWATCH_X + SWATCH_SIZE + 4;
            int textRight = xPosition + width - (item.custom() ? DELETE_ZONE_WIDTH : 4);
            String label = trim(minecraft, item.label(), textRight - textLeft);
            minecraft.fontRenderer.drawStringWithShadow(label, textLeft, rowY + 6, 0xFFFFFF);
            if (item.custom()) drawDeleteGlyph(xPosition + width - 11, rowY + 7, armed);
        }
        Gui.drawRect(
            xPosition,
            yPosition - visibleRows * ROW_HEIGHT - 1,
            xPosition + width,
            yPosition - visibleRows * ROW_HEIGHT,
            BORDER);
    }

    private void scrollSelectionIntoView() {
        if (selectedCustom == null && selectedBuiltIn == null) return;
        int selectedIndex = -1;
        for (int index = 0; index < items.size(); index++) {
            Item item = items.get(index);
            boolean matches = selectedCustom != null ? item.id()
                .equals(selectedCustom.id) : item.builtIn == selectedBuiltIn;
            if (matches) {
                selectedIndex = index;
                break;
            }
        }
        if (selectedIndex < 0) return;
        int visibleRows = visibleRows();
        if (selectedIndex < scrollOffset) scrollOffset = selectedIndex;
        if (selectedIndex >= scrollOffset + visibleRows) scrollOffset = selectedIndex - visibleRows + 1;
        clampScroll();
    }

    private void clampScroll() {
        scrollOffset = Math.max(0, Math.min(scrollOffset, Math.max(0, items.size() - MAX_VISIBLE_ROWS)));
    }

    private int visibleRows() {
        return Math.min(MAX_VISIBLE_ROWS, items.size());
    }

    private BackgroundColorPreset findCustom(String id) {
        for (BackgroundColorPreset preset : customs) {
            if (preset.id.equals(id)) return preset;
        }
        return null;
    }

    private BackgroundColorPreset findCustom(int red, int green, int blue) {
        for (BackgroundColorPreset preset : customs) {
            if (preset.matches(red, green, blue)) return preset;
        }
        return null;
    }

    private String trim(Minecraft minecraft, String text, int maximumWidth) {
        return minecraft.fontRenderer.trimStringToWidth(text, Math.max(1, maximumWidth));
    }

    /** A colour chip; transparent is drawn as a checkerboard because it has no colour of its own. */
    private static void drawSwatch(int x, int y, int size, boolean transparent, int red, int green, int blue) {
        if (transparent) {
            for (int row = 0; row < size; row += 2) {
                for (int column = 0; column < size; column += 2) {
                    boolean dark = ((row / 2) + (column / 2)) % 2 == 0;
                    Gui.drawRect(
                        x + column,
                        y + row,
                        x + Math.min(column + 2, size),
                        y + Math.min(row + 2, size),
                        dark ? 0xFF606060 : 0xFFD0D0D0);
                }
            }
        } else {
            Gui.drawRect(x, y, x + size, y + size, 0xFF000000 | red << 16 | green << 8 | blue);
        }
        Gui.drawRect(x - 1, y - 1, x + size + 1, y + size, BORDER);
        Gui.drawRect(x, y + size, x + size + 1, y + size + 1, BORDER);
        Gui.drawRect(x - 1, y, x, y + size, BORDER);
        Gui.drawRect(x + size, y, x + size + 1, y + size, BORDER);
    }

    /** A small cross drawn from pixels, because the default font has no reliable multiplication sign glyph. */
    private static void drawDeleteGlyph(int x, int y, boolean armed) {
        int color = armed ? 0xFFFF6060 : 0xFFC8C8C8;
        for (int step = 0; step < 6; step++) {
            Gui.drawRect(x + step, y + step, x + step + 1, y + step + 1, color);
            Gui.drawRect(x + 5 - step, y + step, x + 6 - step, y + step + 1, color);
        }
    }
}

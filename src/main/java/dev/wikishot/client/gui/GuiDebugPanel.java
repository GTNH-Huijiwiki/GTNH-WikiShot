package dev.wikishot.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.resources.I18n;

import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.render.CameraState;

/** Read-only diagnostics overlay. It never changes the active preview or export request. */
final class GuiDebugPanel {

    private static final int PADDING = 8;
    private final Minecraft minecraft;
    private int left;
    private int top;
    private int right;
    private int bottom;

    GuiDebugPanel(Minecraft minecraft) {
        this.minecraft = minecraft;
    }

    void setBounds(int left, int top, int right, int bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    boolean contains(int mouseX, int mouseY) {
        return mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
    }

    void draw(RenderModule module, RenderSubjectDescriptor subject, CameraInteractionState requested,
        GuiPreviewController preview) {
        Gui.drawRect(left, top, right, bottom, 0xF2181818);
        Gui.drawRect(left, top, right, top + 22, 0xFF303030);
        minecraft.fontRenderer
            .drawStringWithShadow(I18n.format("gui.wikishot.debug.title"), left + PADDING, top + 7, 0xFFFFFF);

        List<String> lines = new ArrayList<>();
        lines.add(I18n.format("gui.wikishot.debug.module", module == null ? "-" : module.descriptor().id));
        lines.add(I18n.format("gui.wikishot.debug.subject", subject == null ? "-" : subject.id));
        lines.add(I18n.format("gui.wikishot.debug.class", subject == null ? "-" : dash(subject.implementationClass)));
        lines.add(I18n.format("gui.wikishot.debug.renderer", dash(preview.rendererName())));
        lines.add(
            I18n.format(
                "gui.wikishot.debug.preview",
                preview.target()
                    .width(),
                preview.target()
                    .height(),
                String.format(Locale.ROOT, "%.1f", preview.renderMilliseconds()),
                preview.state()
                    .name()));
        lines.add(
            I18n.format(
                "gui.wikishot.debug.camera",
                requested == null ? "-" : compact(requested.azimuth),
                requested == null ? "-" : compact(requested.elevation),
                requested == null ? "-" : String.format(Locale.ROOT, "%.3f", requested.orthographicScale)));
        if (requested != null) {
            lines.add(
                I18n.format(
                    "gui.wikishot.debug.offset",
                    compact(requested.targetOffsetX),
                    compact(requested.targetOffsetY),
                    compact(requested.targetOffsetZ)));
        }
        CameraState resolved = preview.resolvedCamera();
        if (resolved != null) {
            lines.add(
                I18n.format(
                    "gui.wikishot.debug.resolved",
                    compact(resolved.yaw),
                    compact(resolved.pitch),
                    compact(resolved.orthographicHalfHeight),
                    compact(resolved.nearPlane),
                    compact(resolved.farPlane)));
            lines.add(
                I18n.format(
                    "gui.wikishot.debug.target",
                    compact(resolved.targetX),
                    compact(resolved.targetY),
                    compact(resolved.targetZ)));
        }
        lines.addAll(preview.debugLines());

        int y = top + 28;
        int width = right - left - PADDING * 2;
        for (String line : lines) {
            List<String> wrapped = minecraft.fontRenderer.listFormattedStringToWidth(line, width);
            for (String part : wrapped) {
                if (y + 9 >= bottom) return;
                minecraft.fontRenderer.drawString(part, left + PADDING, y, 0xC8D3DE);
                y += 10;
            }
            y += 3;
        }
    }

    private static String dash(String value) {
        return value == null || value.isEmpty() ? "-" : value;
    }

    private static String compact(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}

package dev.wikishot.client.module;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;

import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ModuleDescriptor;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.SubjectCatalog;

public final class EntityPortraitModule implements RenderModule {

    public static final String ID = "entity_portrait";
    private static final AtomicLong CATALOG_REVISION = new AtomicLong();

    @Override
    public ModuleDescriptor descriptor() {
        return new ModuleDescriptor(
            ID,
            I18n.format("gui.wikishot.module.entity_portrait"),
            I18n.format("gui.wikishot.module.entity_portrait.description"),
            ModuleDescriptor.PreviewCost.LIGHT);
    }

    @Override
    public SubjectCatalog snapshotSubjects() {
        return EntitySubjectCatalog.capture(CATALOG_REVISION.incrementAndGet());
    }

    @Override
    public RenderSubjectSession openSession(String subjectId) throws Exception {
        return EntityPortraitSession.open(Minecraft.getMinecraft(), subjectId);
    }

    @Override
    public String exportFileStem(String subjectId) {
        return subjectId;
    }

    @Override
    public CameraInteractionState defaultCamera() {
        return CameraInteractionState.orthographic(-35.0F, 15.0F);
    }

    @Override
    public List<CameraPreset> builtInCameraPresets() {
        return java.util.Collections.unmodifiableList(
            Arrays.asList(
                preset("front", "gui.wikishot.preset.front", 0.0F, 8.0F),
                preset("back", "gui.wikishot.preset.back", 180.0F, 8.0F),
                preset("left", "gui.wikishot.preset.left", -90.0F, 8.0F),
                preset("right", "gui.wikishot.preset.right", 90.0F, 8.0F),
                preset("top", "gui.wikishot.preset.top", 0.0F, 85.0F),
                preset("bottom", "gui.wikishot.preset.bottom", 0.0F, -85.0F),
                preset("front_left_vertex", "gui.wikishot.preset.front_left_vertex", -45.0F, 35.0F),
                preset("front_right_vertex", "gui.wikishot.preset.front_right_vertex", 45.0F, 35.0F),
                preset("back_left_vertex", "gui.wikishot.preset.back_left_vertex", -135.0F, 35.0F),
                preset("back_right_vertex", "gui.wikishot.preset.back_right_vertex", 135.0F, 35.0F)));
    }

    private static CameraPreset preset(String id, String translationKey, float azimuth, float elevation) {
        return new CameraPreset(
            ID + "." + id,
            ID,
            I18n.format(translationKey),
            CameraPreset.Source.BUILT_IN,
            CameraInteractionState.orthographic(azimuth, elevation));
    }
}

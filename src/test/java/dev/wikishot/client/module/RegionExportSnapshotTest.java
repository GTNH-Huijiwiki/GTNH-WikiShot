package dev.wikishot.client.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.Collections;

import net.minecraft.block.Block;
import net.minecraft.client.resources.FolderResourcePack;
import net.minecraft.client.resources.LanguageManager;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.world.biome.BiomeGenBase;

import org.junit.jupiter.api.Test;

import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.selection.BlockPosition;
import dev.wikishot.selection.RegionSelection;

class RegionExportSnapshotTest {

    @Test
    void queuedPictureAndSceneKeepTheirRegionAndLightingAcrossImportsAndRetries() throws Exception {
        SimpleReloadableResourceManager resources = new SimpleReloadableResourceManager(null);
        resources.reloadResourcePack(new FolderResourcePack(new File("src/main/resources")));
        new LanguageManager(null, "en_US").onResourceManagerReload(resources);
        RegionRenderModule module = new RegionRenderModule(OpenedRegion::new);
        RegionSnapshot first = snapshotAt(0, 1);
        RegionSnapshot second = snapshotAt(2, 9);
        module.importSnapshot(first);
        ExportRequest picture = request(module, ExportFormat.PNG);
        ExportRequest scene = request(module, ExportFormat.LIGHTNING_SCENE).withFileSuffix("-top");
        assertTrue(picture.sameSubjectContent(scene));
        String label = module.snapshotSubjects().entries.get(0)
            .displayName();

        module.moduleActions()
            .stream()
            .filter(action -> action.descriptor().id.equals("cycle_lighting"))
            .findFirst()
            .get()
            .execute();
        ExportRequest otherLighting = request(module, ExportFormat.PNG);
        assertFalse(picture.sameSubjectContent(otherLighting));
        assertSame(RegionLightingProfile.SOFT_DAYLIGHT, open(otherLighting, module).lighting);

        module.importSnapshot(second);
        ExportRequest replacement = request(module, ExportFormat.PNG);
        assertFalse(otherLighting.sameSubjectContent(replacement));
        assertSame(second, open(replacement, module).scene);
        assertNotEquals(label, replacement.subjectLabel(module));
        for (ExportRequest queued : new ExportRequest[] { picture, scene, scene.variants(module)
            .get(0) }) {
            assertSame(queued, queued.freezeSubject(module));
            OpenedRegion opened = open(queued, module);
            assertSame(first, opened.scene);
            assertSame(RegionLightingProfile.BRIGHT_STUDIO, opened.lighting);
            assertFalse(opened.includeEntities);
            assertEquals("region-dim0-1_64_0-1_64_0", queued.exportFileStem(module));
            assertEquals(label, queued.subjectLabel(module));
            assertSame(first, open(queued, module).scene);
        }
        assertEquals("-top", scene.fileSuffix);

        ExportRequest archived = picture.withoutSessionSource();
        assertTrue(archived.sameSubjectContent(picture));
        assertFalse(archived.sameSubjectContent(replacement));
        assertEquals(picture.exportFileStem(module), archived.exportFileStem(module));
        assertEquals(label, archived.subjectLabel(module));
        assertThrows(IllegalStateException.class, () -> archived.openSession(module));
        assertSame(first, open(picture, module).scene);
    }

    private static ExportRequest request(RegionRenderModule module, ExportFormat format) {
        return new ExportRequest(
            RegionRenderModule.ID,
            "current_region",
            CameraInteractionState.orthographic(-45, 35),
            new OutputSettings(64, 64, BackgroundSettings.transparent()),
            Collections.singletonMap(RegionRenderModule.INCLUDE_ENTITIES_PARAMETER, "false"),
            format).variants(module)
                .get(0);
    }

    private static OpenedRegion open(ExportRequest request, RegionRenderModule module) throws Exception {
        return (OpenedRegion) request.openSession(module);
    }

    private static RegionSnapshot snapshotAt(int dimension, int x) {
        BlockPosition point = new BlockPosition(x, 64, 0);
        RegionSelection selection = new RegionSelection(dimension, point, point);
        return new RegionSnapshot(
            selection,
            x - 1,
            63,
            -1,
            x + 1,
            65,
            1,
            3,
            3,
            256,
            new Block[27],
            new int[27],
            new int[27],
            new byte[27 * 6],
            new BiomeGenBase[9],
            Collections.emptyList(),
            Collections.emptyList(),
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0L,
            0L);
    }

    private static final class OpenedRegion implements RenderSubjectSession {

        final BlockScene scene;
        final RegionLightingProfile lighting;
        final boolean includeEntities;

        OpenedRegion(BlockScene scene, RegionLightingProfile lighting, boolean includeEntities) {
            this.scene = scene;
            this.lighting = lighting;
            this.includeEntities = includeEntities;
        }

        @Override
        public String subjectId() {
            return scene.sceneId();
        }

        @Override
        public String rendererName() {
            return "region-test";
        }

        @Override
        public CameraState resolveCamera(CameraInteractionState camera, int width, int height) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void render() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {}
    }
}

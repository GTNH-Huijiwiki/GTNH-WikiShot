package dev.wikishot.client.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.client.resources.FileResourcePack;
import net.minecraft.client.resources.FolderResourcePack;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.Language;
import net.minecraft.client.resources.LanguageManager;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.ResourceLocation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import cpw.mods.fml.common.DummyModContainer;
import cpw.mods.fml.common.FMLContainerHolder;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.common.ModMetadata;
import cpw.mods.fml.relauncher.ReflectionHelper;

class RenderEnvironmentTest {

    private static final String TEXTURE = "assets/example/textures/block.png";

    @TempDir
    Path directory;
    private final Resources resources = new Resources();
    private ResourcePackRepository repository;
    private final AtomicInteger modsRead = new AtomicInteger();
    private final RenderEnvironment environment = new RenderEnvironment(() -> {
        modsRead.incrementAndGet();
        return "mods";
    }, () -> repository);

    @BeforeEach
    void observe() {
        repository = new ResourcePackRepository(
            directory.resolve("resourcepacks")
                .toFile(),
            directory.resolve("server-resource-packs")
                .toFile(),
            new DefaultResourcePack(Collections.emptyMap()),
            null,
            new GameSettings());
        environment.observe(resources);
    }

    @Test
    void aFolderEditAfterReloadAndBeforeTheFirstKeyBelongsToTheNextReload() throws IOException {
        assertNull(environment.key(resources, "en_US"));
        assertEquals(0, modsRead.get());
        environment.observe(resources);
        assertEquals(1, resources.listeners.size());
        Path root = directory.resolve("textures");
        Path texture = root.resolve(TEXTURE);
        Files.createDirectories(texture.getParent());
        Files.write(texture, new byte[] { 1 });
        FileTime originalTime = Files.getLastModifiedTime(texture);
        FolderResourcePack pack = new FolderResourcePack(root.toFile());

        reload(pack);
        String renderedA = key("en_US");
        reload(pack);
        Files.write(texture, new byte[] { 2 });
        Files.setLastModifiedTime(texture, originalTime);
        assertEquals(renderedA, key("en_US"));
        assertEquals(renderedA, key("en_US"));

        reload(pack);
        String renderedB = key("en_US");
        assertNotEquals(renderedA, renderedB);
        reload(pack);
        assertEquals(renderedB, key("en_US"));
        assertEquals(1, modsRead.get());
    }

    @Test
    void anArchiveUsesMinecraftsOpenHandleEvenIfThePathNowNamesDifferentBytes() throws IOException {
        File old = archive(directory.resolve("old/display.zip"), 1);
        File replacement = archive(directory.resolve("current/display.zip"), 2);
        try (FileResourcePack mounted = new FileResourcePack(replacement);
            FileResourcePack original = new FileResourcePack(old);
            FileResourcePack updated = new FileResourcePack(replacement)) {
            // Reproduce atomic replacement even on platforms that forbid renaming an open file.
            ReflectionHelper.setPrivateValue(
                FileResourcePack.class,
                mounted,
                new ZipFile(old),
                "resourcePackZipFile",
                "field_110600_d");
            try (InputStream pixels = mounted.getInputStream(new ResourceLocation("example", "textures/block.png"))) {
                assertEquals(1, pixels.read());
            }
            reload(original);
            String renderOfA = key("en_US");
            reload(mounted);
            assertEquals(renderOfA, key("en_US"));
            reload(updated);
            assertNotEquals(renderOfA, key("en_US"));

            RenderEnvironment restarted = new RenderEnvironment(() -> "mods", () -> repository);
            restarted.observe(resources);
            assertNull(restarted.key(resources, "en_US"));
            reload(updated);
            assertEquals(key("en_US"), restarted.key(resources, "en_US"));
        }
    }

    @Test
    void priorityComesFromTheMountedStackEvenIfTheRepositoryRetainsAnUnusedServerPack() throws IOException {
        File serverDirectory = directory.resolve("server-resource-packs")
            .toFile();
        DefaultResourcePack builtin = new DefaultResourcePack(Collections.emptyMap());
        try (FileResourcePack a = new FileResourcePack(archive(directory.resolve("A.zip"), 1));
            FileResourcePack b = new FileResourcePack(archive(directory.resolve("B.zip"), 2));
            FileResourcePack server = new FileResourcePack(
                archive(
                    serverDirectory.toPath()
                        .resolve("server.zip"),
                    3))) {
            reload(builtin);
            String justDefaults = key("en_US");
            reload(builtin, a);
            String justA = key("en_US");
            reload(builtin, b);
            assertNotEquals(justA, key("en_US"));
            reload(builtin, a, b);
            String aThenB = key("en_US");
            reload(builtin, b, a);
            assertNotEquals(aThenB, key("en_US"));

            ReflectionHelper.setPrivateValue(ResourcePackRepository.class, repository, server, "field_148532_f");
            reload(builtin, a, server);
            assertNotEquals(justA, key("en_US"));
            // After stitching fails, Minecraft clears the selected local entries and mounts only its defaults.
            repository.func_148527_a(Collections.emptyList());
            reload(builtin);
            assertSame(server, repository.func_148530_e());
            assertEquals(justDefaults, key("en_US"));
        }
    }

    @Test
    void rawLanguageStillDistinguishesTranslationsWhenLanguageMetadataFallsBackToEnglish() {
        GameSettings settings = new GameSettings();
        settings.language = "xx_XX";
        LanguageManager languages = new LanguageManager(null, settings.language);
        Map<String, Language> metadata = ReflectionHelper
            .getPrivateValue(LanguageManager.class, languages, "languageMap", "field_135046_d");
        metadata.put("en_US", new Language("en_US", "US", "English", false));
        assertEquals(
            "en_US",
            languages.getCurrentLanguage()
                .getLanguageCode());

        reload(new DefaultResourcePack(Collections.emptyMap()));
        assertNotEquals(
            key(settings.language),
            key(
                languages.getCurrentLanguage()
                    .getLanguageCode()));
    }

    @Test
    void generatedPacksReuseTheirKeyAcrossStartsAndDistinguishPriorityNamesClassesAndOwners() {
        VirtualPack first = new VirtualPack("IC2");
        VirtualPack second = new VirtualPack("Generated sounds");
        reload(first, second);
        String installed = key("en_US");
        RenderEnvironment restarted = new RenderEnvironment(() -> "mods", () -> repository);
        Resources nextClient = new Resources();
        restarted.observe(nextClient);
        nextClient.reloadResources(Arrays.asList(new VirtualPack("IC2"), new VirtualPack("Generated sounds")));
        assertEquals(installed, restarted.key(nextClient, "en_US"));

        reload(second, first);
        assertNotEquals(installed, key("en_US"));
        reload(first, new VirtualPack("Different pack"));
        assertNotEquals(installed, key("en_US"));
        reload(first, new VirtualPack("Generated sounds") {});
        assertNotEquals(installed, key("en_US"));
        reload(new OwnedPack("firstmod"));
        String firstOwner = key("en_US");
        reload(new OwnedPack("secondmod"));
        assertNotEquals(firstOwner, key("en_US"));
        reload(new VirtualPack(null));
        String unnamed = key("en_US");
        reload(new VirtualPack(null));
        assertEquals(unnamed, key("en_US"));
    }

    @Test
    void onlyTheExplicitlySelectedOrServerProvidedInstanceOfAnOpaquePackBypassesReuse() throws Exception {
        VirtualPack generated = new VirtualPack("Generated");
        VirtualPack selected = new VirtualPack("Generated");
        assertEquals(generated, selected);
        reload(generated);
        String installed = key("en_US");
        select(selected);
        reload(generated);
        assertEquals(installed, key("en_US"));
        reload(selected);
        assertNull(environment.key(resources, "en_US"));
        repository.func_148527_a(Collections.emptyList());
        reload(selected);
        assertEquals(installed, key("en_US"));

        ReflectionHelper.setPrivateValue(ResourcePackRepository.class, repository, generated, "field_148532_f");
        reload(generated);
        assertNull(environment.key(resources, "en_US"));
        reload(selected);
        assertEquals(installed, key("en_US"));
    }

    private void select(IResourcePack pack) throws ReflectiveOperationException {
        // A mod can wrap the IResourcePack kept by a selected repository entry.
        Constructor<ResourcePackRepository.Entry> constructor = ResourcePackRepository.Entry.class
            .getDeclaredConstructor(ResourcePackRepository.class, File.class);
        constructor.setAccessible(true);
        ResourcePackRepository.Entry entry = constructor.newInstance(
            repository,
            directory.resolve("selected")
                .toFile());
        ReflectionHelper
            .setPrivateValue(ResourcePackRepository.Entry.class, entry, pack, "reResourcePack", "field_110524_c");
        repository.func_148527_a(Collections.singletonList(entry));
    }

    private String key(String language) {
        String key = environment.key(resources, language);
        assertNotNull(key);
        return key;
    }

    private void reload(IResourcePack... packs) {
        resources.reloadResources(Arrays.asList(packs));
    }

    private static class VirtualPack implements IResourcePack {

        private final String name;

        VirtualPack(String name) {
            this.name = name;
        }

        @Override
        public Set<String> getResourceDomains() {
            return Collections.singleton("generated");
        }

        @Override
        public boolean resourceExists(ResourceLocation location) {
            return "generated".equals(location.getResourceDomain());
        }

        @Override
        public InputStream getInputStream(ResourceLocation location) {
            return new ByteArrayInputStream(new byte[] { 1 });
        }

        @Override
        public IMetadataSection getPackMetadata(IMetadataSerializer serializer, String section) {
            return null;
        }

        @Override
        public BufferedImage getPackImage() {
            return null;
        }

        @Override
        public String getPackName() {
            return name == null ? super.toString() : name;
        }

        // Equal-looking packs can still have distinct owners in the repository.
        @Override
        public boolean equals(Object other) {
            return this == other
                || name != null && other instanceof VirtualPack && name.equals(((VirtualPack) other).name);
        }

        @Override
        public int hashCode() {
            return name == null ? super.hashCode() : name.hashCode();
        }
    }

    private static final class OwnedPack extends VirtualPack implements FMLContainerHolder {

        private final ModContainer mod;

        OwnedPack(String modId) {
            super("Generated textures");
            ModMetadata metadata = new ModMetadata();
            metadata.modId = modId;
            mod = new DummyModContainer(metadata);
        }

        @Override
        public ModContainer getFMLContainer() {
            return mod;
        }
    }

    /** Uses Minecraft's actual per-domain mounting and lookup while omitting Forge's game-window progress overlay. */
    private static final class Resources extends SimpleReloadableResourceManager {

        final List<IResourceManagerReloadListener> listeners = new ArrayList<>();

        Resources() {
            super(null);
        }

        @Override
        public void registerReloadListener(IResourceManagerReloadListener listener) {
            listeners.add(listener);
            listener.onResourceManagerReload(this);
        }

        @Override
        public void reloadResources(List<IResourcePack> packs) {
            Map<?, ?> domains = ReflectionHelper.getPrivateValue(
                SimpleReloadableResourceManager.class,
                this,
                "domainResourceManagers",
                "field_110548_a");
            domains.clear();
            getResourceDomains().clear();
            for (IResourcePack pack : packs) reloadResourcePack(pack);
            for (IResourceManagerReloadListener listener : listeners) listener.onResourceManagerReload(this);
        }
    }

    private static File archive(Path path, int pixel) throws IOException {
        Files.createDirectories(path.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            ZipEntry entry = new ZipEntry(TEXTURE);
            entry.setTime(1000000000000L);
            zip.putNextEntry(entry);
            zip.write(pixel);
        }
        return path.toFile();
    }
}

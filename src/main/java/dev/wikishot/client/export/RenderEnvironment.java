package dev.wikishot.client.export;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.ResourcePackRepository;

import org.apache.commons.codec.digest.DigestUtils;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import dev.wikishot.WikiShot;

/** Observes the client resource reload that supplied the textures, before a queued export can use them. */
public final class RenderEnvironment implements IResourceManagerReloadListener {

    private static final RenderEnvironment CLIENT = new RenderEnvironment(
        RenderEnvironment::installedMods,
        () -> Minecraft.getMinecraft()
            .getResourcePackRepository());

    private final Supplier<String> readMods;
    private final Supplier<ResourcePackRepository> repository;
    private String mods;
    private IReloadableResourceManager watchedManager;
    private String snapshot;

    RenderEnvironment(Supplier<String> readMods, Supplier<ResourcePackRepository> repository) {
        this.readMods = readMods;
        this.repository = repository;
    }

    /** Installed during FML client initialization, before its final startup resource reload. */
    public static void register() {
        IResourceManager manager = Minecraft.getMinecraft()
            .getResourceManager();
        if (manager instanceof IReloadableResourceManager) CLIENT.observe((IReloadableResourceManager) manager);
    }

    synchronized void observe(IReloadableResourceManager manager) {
        if (manager == watchedManager) return;
        snapshot = null;
        watchedManager = null;
        // Registration immediately invokes this listener against an already loaded atlas. Only a real reload
        // establishes when those bytes were loaded, so start observing after the registration callback returns.
        manager.registerReloadListener(this);
        watchedManager = manager;
    }

    @Override
    public synchronized void onResourceManagerReload(IResourceManager manager) {
        if (manager != watchedManager) return;
        snapshot = null;
        try {
            if (mods == null) mods = readMods.get();
            snapshot = mods + "\nmounted-packs-v3 " + MountedResourcePacks.fingerprint(manager, repository.get());
        } catch (IOException | RuntimeException | LinkageError failure) {
            WikiShot.LOG.warn("Render cache unavailable for this resource reload", failure);
        }
    }

    static String current() {
        Minecraft minecraft = Minecraft.getMinecraft();
        // getCurrentLanguage() falls back to English when the selected language no longer has pack metadata.
        // GameSettings.language is the raw selection passed to LanguageManager to load the translation tables.
        return CLIENT.key(minecraft.getResourceManager(), minecraft.gameSettings.language);
    }

    synchronized String key(IResourceManager manager, String selectedLanguage) {
        return manager == watchedManager && snapshot != null ? snapshot + '\n' + selectedLanguage : null;
    }

    private static String installedMods() {
        Map<String, String> mods = new TreeMap<>();
        for (ModContainer mod : Loader.instance()
            .getActiveModList()) {
            File source = mod.getSource();
            String jar = source != null && source.isFile() ? source.getName() + ':' + source.length() : "";
            String id = mod.getModId()
                .toLowerCase(Locale.ROOT);
            if (source != null && source.isFile() && (id.equals(WikiShot.MODID) || id.equals("lightning"))) {
                try (InputStream stream = Files.newInputStream(source.toPath())) {
                    jar = DigestUtils.sha1Hex(stream);
                } catch (IOException unreadable) {
                    throw new IllegalStateException("Cannot read " + source, unreadable);
                }
            }
            mods.put(id, mod.getVersion() + ' ' + jar);
        }
        return DigestUtils.sha1Hex(mods.toString());
    }
}

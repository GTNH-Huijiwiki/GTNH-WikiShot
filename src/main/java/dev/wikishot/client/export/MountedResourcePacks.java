package dev.wikishot.client.export;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import net.minecraft.client.resources.AbstractResourcePack;
import net.minecraft.client.resources.FallbackResourceManager;
import net.minecraft.client.resources.FileResourcePack;
import net.minecraft.client.resources.FolderResourcePack;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.resources.SimpleReloadableResourceManager;

import org.apache.commons.codec.binary.Hex;
import org.apache.commons.codec.digest.DigestUtils;

import cpw.mods.fml.client.FMLFileResourcePack;
import cpw.mods.fml.client.FMLFolderResourcePack;
import cpw.mods.fml.common.FMLContainerHolder;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.relauncher.ReflectionHelper;

/** Captures each domain's mounted pack order, file-backed contents and installed providers of generated resources. */
final class MountedResourcePacks {

    private MountedResourcePacks() {}

    static String fingerprint(IResourceManager manager, ResourcePackRepository repository) throws IOException {
        if (!(manager instanceof SimpleReloadableResourceManager)) {
            throw new IOException(
                "Unsupported resource manager: " + manager.getClass()
                    .getName());
        }
        if (repository == null) throw new IOException("Cannot identify selected resource packs");
        // The repository can retain a server pack after a failed reload. It only tells us who selected a pack;
        // the actual bytes and priorities below come exclusively from the mounted domain stacks.
        Set<IResourcePack> selected = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ResourcePackRepository.Entry entry : repository.getRepositoryEntries()) {
            selected.add(entry.getResourcePack());
        }
        IResourcePack server = repository.func_148530_e();
        if (server != null) selected.add(server);
        Map<String, FallbackResourceManager> mounted = ReflectionHelper.getPrivateValue(
            SimpleReloadableResourceManager.class,
            (SimpleReloadableResourceManager) manager,
            "domainResourceManagers",
            "field_110548_a");
        MessageDigest environment = DigestUtils.getSha1Digest();
        Map<IResourcePack, byte[]> content = new IdentityHashMap<>();
        for (Map.Entry<String, FallbackResourceManager> domain : new TreeMap<>(mounted).entrySet()) {
            List<IResourcePack> ordered = ReflectionHelper
                .getPrivateValue(FallbackResourceManager.class, domain.getValue(), "resourcePacks", "field_110540_a");
            MessageDigest stack = DigestUtils.getSha1Digest();
            for (IResourcePack pack : ordered) {
                byte[] hash = content.get(pack);
                if (hash == null) {
                    hash = packDigest(pack, selected.contains(pack));
                    content.put(pack, hash);
                }
                addNamedDigest(stack, stablePackName(pack), hash);
            }
            addNamedDigest(environment, domain.getKey(), stack.digest());
        }
        return Hex.encodeHexString(environment.digest());
    }

    private static byte[] packDigest(IResourcePack pack, boolean selected) throws IOException {
        Class<?> type = pack.getClass();
        if (type == FileResourcePack.class || (selected && type == FMLFileResourcePack.class)) {
            ZipFile mounted = ReflectionHelper.getPrivateValue(
                FileResourcePack.class,
                (FileResourcePack) pack,
                "resourcePackZipFile",
                "field_110600_d");
            if (mounted == null) throw new IOException("Resource archive is not open: " + pack.getPackName());
            return archiveDigest(mounted);
        }
        if (type == FolderResourcePack.class || type == FMLFolderResourcePack.class) {
            File root = ReflectionHelper.getPrivateValue(
                AbstractResourcePack.class,
                (FolderResourcePack) pack,
                "resourcePackFile",
                "field_110597_b");
            return folderDigest(root.toPath());
        }
        if (selected) {
            // User- and server-selected custom packs can change independently of the mod installation.
            throw new IOException(
                "Cannot fingerprint selected resource pack " + pack.getPackName() + " (" + type.getName() + ")");
        }
        // Generated packs added by the game or installed mods are part of the mod environment. Keep their
        // identities and priorities in the key without requiring a disk representation for virtual resources.
        String provider = type.getName();
        if (pack instanceof FMLContainerHolder) {
            ModContainer mod = ((FMLContainerHolder) pack).getFMLContainer();
            if (mod != null) provider += '\0' + mod.getModId();
        }
        return DigestUtils.sha1(provider);
    }

    private static String stablePackName(IResourcePack pack) {
        String name = pack.getPackName();
        String type = pack.getClass()
            .getName();
        // A pack returning Object.toString() has no persistent name.
        return name == null || name.equals(type + '@' + Integer.toHexString(System.identityHashCode(pack))) ? type
            : name;
    }

    private static byte[] archiveDigest(ZipFile mounted) throws IOException {
        TreeSet<String> names = new TreeSet<>();
        Enumeration<? extends ZipEntry> entries = mounted.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!entry.isDirectory() && (name.startsWith("assets/") || "pack.mcmeta".equals(name))) names.add(name);
        }
        MessageDigest digest = DigestUtils.getSha1Digest();
        for (String name : names) {
            // FileResourcePack resolves names on this already-open ZipFile. Its original path may now point elsewhere.
            try (InputStream stream = mounted.getInputStream(mounted.getEntry(name))) {
                addNamedDigest(digest, name, DigestUtils.sha1(stream));
            }
        }
        return digest.digest();
    }

    private static byte[] folderDigest(Path root) throws IOException {
        MessageDigest digest = DigestUtils.getSha1Digest();
        List<Path> files;
        // Folder packs can have linked textures. NIO rejects directory cycles instead of hashing a partial tree.
        try (Stream<Path> tree = Files.walk(root.resolve("assets"), FileVisitOption.FOLLOW_LINKS)) {
            files = tree.filter(Files::isRegularFile)
                .sorted(Comparator.comparing(path -> relativeName(root, path)))
                .collect(Collectors.toList());
        } catch (UncheckedIOException unreadable) {
            throw unreadable.getCause();
        }
        Path metadata = root.resolve("pack.mcmeta");
        if (Files.isRegularFile(metadata)) files.add(metadata);
        for (Path file : files) {
            try (InputStream stream = Files.newInputStream(file)) {
                addNamedDigest(digest, relativeName(root, file), DigestUtils.sha1(stream));
            }
        }
        return digest.digest();
    }

    private static String relativeName(Path root, Path file) {
        return root.relativize(file)
            .toString()
            .replace(File.separatorChar, '/');
    }

    private static void addNamedDigest(MessageDigest digest, String name, byte[] content) {
        digest.update(name.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
        digest.update(content);
    }
}

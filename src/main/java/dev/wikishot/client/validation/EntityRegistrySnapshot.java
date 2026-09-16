package dev.wikishot.client.validation;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.boss.IBossDisplayData;
import net.minecraft.entity.monster.IMob;

import dev.wikishot.WikiShot;

final class EntityRegistrySnapshot {

    final List<Entry> entries;
    final Entry requested;
    final int uniqueClasses;
    final int moddedEntries;
    final int moddedLivingEntries;
    final int hostileEntries;
    final int bossEntries;
    final int exactRendererEntries;

    private EntityRegistrySnapshot(List<Entry> entries, Entry requested, int uniqueClasses, int moddedEntries,
        int moddedLivingEntries, int hostileEntries, int bossEntries, int exactRendererEntries) {
        this.entries = entries;
        this.requested = requested;
        this.uniqueClasses = uniqueClasses;
        this.moddedEntries = moddedEntries;
        this.moddedLivingEntries = moddedLivingEntries;
        this.hostileEntries = hostileEntries;
        this.bossEntries = bossEntries;
        this.exactRendererEntries = exactRendererEntries;
    }

    static EntityRegistrySnapshot capture(String requestedId, File output, String runId) throws IOException {
        List<Entry> entries = new ArrayList<>();
        Set<Class<? extends Entity>> uniqueClasses = new HashSet<>();
        int modded = 0;
        int moddedLiving = 0;
        int hostile = 0;
        int bosses = 0;
        int exactRenderers = 0;

        for (Object rawEntry : EntityList.stringToClassMapping.entrySet()) {
            Map.Entry<?, ?> mapping = (Map.Entry<?, ?>) rawEntry;
            if (!(mapping.getKey() instanceof String) || !(mapping.getValue() instanceof Class)) continue;
            Class<?> rawClass = (Class<?>) mapping.getValue();
            if (!Entity.class.isAssignableFrom(rawClass)) continue;

            @SuppressWarnings("unchecked")
            Class<? extends Entity> entityClass = (Class<? extends Entity>) rawClass;
            String id = (String) mapping.getKey();
            boolean isModded = !entityClass.getName()
                .startsWith("net.minecraft.");
            boolean isLiving = EntityLivingBase.class.isAssignableFrom(entityClass);
            boolean isHostile = IMob.class.isAssignableFrom(entityClass);
            boolean isBoss = IBossDisplayData.class.isAssignableFrom(entityClass);
            Render renderer = RenderManager.instance.entityRenderMap.get(entityClass);
            String rendererClass = renderer == null ? ""
                : renderer.getClass()
                    .getName();

            entries.add(new Entry(id, entityClass, rendererClass, isModded, isLiving, isHostile, isBoss));
            uniqueClasses.add(entityClass);
            if (isModded) modded++;
            if (isModded && isLiving) moddedLiving++;
            if (isHostile) hostile++;
            if (isBoss) bosses++;
            if (renderer != null) exactRenderers++;
        }

        Collections.sort(entries, Comparator.comparing(entry -> entry.id.toLowerCase(java.util.Locale.ROOT)));
        Entry requested = resolve(entries, requestedId);
        EntityRegistrySnapshot snapshot = new EntityRegistrySnapshot(
            entries,
            requested,
            uniqueClasses.size(),
            modded,
            moddedLiving,
            hostile,
            bosses,
            exactRenderers);
        snapshot.write(output);
        WikiShot.LOG.info(
            "[entity:{}] Registry scan: entries={}, uniqueClasses={}, moddedEntries={}, moddedLiving={}, "
                + "hostile={}, bosses={}, exactRenderers={}, dump={}",
            runId,
            entries.size(),
            snapshot.uniqueClasses,
            snapshot.moddedEntries,
            snapshot.moddedLivingEntries,
            snapshot.hostileEntries,
            snapshot.bossEntries,
            snapshot.exactRendererEntries,
            output.getAbsolutePath());
        if (requested == null) {
            throw new IllegalArgumentException(
                "Entity registry does not contain '" + requestedId + "'; see " + output.getAbsolutePath());
        }
        WikiShot.LOG.info(
            "[entity:{}] Registry target: requested={}, resolved={}, class={}, exactRenderer={}, "
                + "flags={{modded={}, living={}, hostile={}, boss={}}}",
            runId,
            requestedId,
            requested.id,
            requested.entityClass.getName(),
            requested.rendererClass.isEmpty() ? "<inherited-or-missing>" : requested.rendererClass,
            requested.modded,
            requested.living,
            requested.hostile,
            requested.boss);
        return snapshot;
    }

    private static Entry resolve(List<Entry> entries, String requestedId) {
        for (Entry entry : entries) {
            if (entry.id.equals(requestedId)) return entry;
        }
        for (Entry entry : entries) {
            if (entry.id.equalsIgnoreCase(requestedId) || entry.entityClass.getName()
                .equalsIgnoreCase(requestedId)
                || entry.entityClass.getSimpleName()
                    .equalsIgnoreCase(requestedId)) {
                return entry;
            }
        }
        return null;
    }

    private void write(File output) throws IOException {
        try (BufferedWriter writer = new BufferedWriter(
            new OutputStreamWriter(new FileOutputStream(output), StandardCharsets.UTF_8))) {
            writer.write("entity_id\tentity_class\texact_renderer\tmodded\tliving\thostile\tboss");
            writer.newLine();
            for (Entry entry : entries) {
                writer.write(entry.id);
                writer.write('\t');
                writer.write(entry.entityClass.getName());
                writer.write('\t');
                writer.write(entry.rendererClass);
                writer.write('\t');
                writer.write(Boolean.toString(entry.modded));
                writer.write('\t');
                writer.write(Boolean.toString(entry.living));
                writer.write('\t');
                writer.write(Boolean.toString(entry.hostile));
                writer.write('\t');
                writer.write(Boolean.toString(entry.boss));
                writer.newLine();
            }
        }
    }

    static final class Entry {

        final String id;
        final Class<? extends Entity> entityClass;
        final String rendererClass;
        final boolean modded;
        final boolean living;
        final boolean hostile;
        final boolean boss;

        private Entry(String id, Class<? extends Entity> entityClass, String rendererClass, boolean modded,
            boolean living, boolean hostile, boolean boss) {
            this.id = id;
            this.entityClass = entityClass;
            this.rendererClass = rendererClass;
            this.modded = modded;
            this.living = living;
            this.hostile = hostile;
            this.boss = boss;
        }
    }
}

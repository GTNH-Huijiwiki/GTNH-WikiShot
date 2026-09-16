package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.resources.I18n;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.boss.IBossDisplayData;
import net.minecraft.entity.monster.IMob;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.registry.LanguageRegistry;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectCatalog;

/** Builds GUI metadata from the live registry without constructing any entity instances. */
final class EntitySubjectCatalog {

    private EntitySubjectCatalog() {}

    static SubjectCatalog capture(long revision) {
        List<RenderSubjectDescriptor> subjects = new ArrayList<>();
        int hostile = 0;
        int bosses = 0;
        int modded = 0;

        for (Object rawEntry : EntityList.stringToClassMapping.entrySet()) {
            Map.Entry<?, ?> mapping = (Map.Entry<?, ?>) rawEntry;
            if (!(mapping.getKey() instanceof String) || !(mapping.getValue() instanceof Class)) continue;
            Class<?> entityClass = (Class<?>) mapping.getValue();
            if (!EntityLivingBase.class.isAssignableFrom(entityClass)) continue;

            String id = (String) mapping.getKey();
            boolean isHostile = IMob.class.isAssignableFrom(entityClass);
            boolean isBoss = IBossDisplayData.class.isAssignableFrom(entityClass);
            boolean isModded = !entityClass.getName()
                .startsWith("net.minecraft.");
            String fallbackName = humanize(registryPath(id));
            String[] translationKeys = translationKeys(id, entityClass);
            String englishName = findLanguageName(translationKeys, "en_US");
            if (englishName.isEmpty()) englishName = fallbackName;
            String chineseName = findLanguageName(translationKeys, "zh_CN");
            String localizedName = findCurrentLocalizedName(translationKeys, englishName);
            if (chineseName.isEmpty() && isCurrentLanguage("zh_CN") && !localizedName.equals(englishName)) {
                chineseName = localizedName;
            }
            String modId = inferModId(id, isModded);
            List<String> tags = new ArrayList<>(Arrays.asList("living", isModded ? "modded" : "vanilla"));
            if (isHostile) tags.add("hostile");
            if (isBoss) tags.add("boss");

            subjects.add(
                new RenderSubjectDescriptor(
                    id,
                    localizedName,
                    englishName,
                    modId,
                    entityClass.getName(),
                    englishName,
                    chineseName,
                    Arrays.asList(entityClass.getSimpleName(), registryPath(id), englishName, chineseName),
                    tags));
            if (isHostile) hostile++;
            if (isBoss) bosses++;
            if (isModded) modded++;
        }

        Collections.sort(
            subjects,
            Comparator.comparing(
                (RenderSubjectDescriptor subject) -> subject.displayName()
                    .toLowerCase(Locale.ROOT))
                .thenComparing(subject -> subject.id.toLowerCase(Locale.ROOT)));
        WikiShot.LOG.info(
            "GUI entity catalog captured: revision={}, livingEntries={}, modded={}, hostile={}, bosses={}",
            revision,
            subjects.size(),
            modded,
            hostile,
            bosses);
        return new SubjectCatalog(revision, subjects);
    }

    private static String[] translationKeys(String id, Class<?> entityClass) {
        String path = registryPath(id);
        String simpleName = entityClass.getSimpleName();
        if (simpleName.startsWith("Entity") && simpleName.length() > "Entity".length()) {
            simpleName = simpleName.substring("Entity".length());
        }
        return new String[] { "entity." + id + ".name", "entity." + path + ".name", "entity." + simpleName + ".name" };
    }

    private static String findCurrentLocalizedName(String[] keys, String fallbackName) {
        for (String key : keys) {
            String translated = I18n.format(key);
            if (!translated.equals(key) && !translated.trim()
                .isEmpty()) {
                return translated;
            }
        }
        return fallbackName;
    }

    private static String findLanguageName(String[] keys, String language) {
        LanguageRegistry registry = LanguageRegistry.instance();
        for (String key : keys) {
            String translated = registry.getStringLocalization(key, language);
            if (translated != null && !translated.trim()
                .isEmpty()) {
                return translated.trim();
            }
        }
        return "";
    }

    private static boolean isCurrentLanguage(String language) {
        String current = FMLCommonHandler.instance()
            .getCurrentLanguage();
        return current != null && current.equalsIgnoreCase(language);
    }

    private static String inferModId(String id, boolean modded) {
        int colon = id.indexOf(':');
        int dot = id.indexOf('.');
        int delimiter = colon >= 0 && dot >= 0 ? Math.min(colon, dot) : Math.max(colon, dot);
        if (delimiter > 0) return id.substring(0, delimiter);
        return modded ? "modded" : "minecraft";
    }

    private static String registryPath(String id) {
        int colon = id.lastIndexOf(':');
        int dot = id.lastIndexOf('.');
        int delimiter = Math.max(colon, dot);
        return delimiter >= 0 && delimiter + 1 < id.length() ? id.substring(delimiter + 1) : id;
    }

    private static String humanize(String value) {
        String spaced = value.replace('_', ' ')
            .replace('-', ' ')
            .replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ");
        return spaced.isEmpty() ? value : spaced;
    }
}

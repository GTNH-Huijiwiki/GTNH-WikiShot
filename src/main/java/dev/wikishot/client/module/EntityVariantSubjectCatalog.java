package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;

import cpw.mods.fml.common.FMLCommonHandler;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectCatalog;

/** Builds variant GUI metadata from provider declarations without constructing any entity instance. */
final class EntityVariantSubjectCatalog {

    private EntityVariantSubjectCatalog() {}

    static SubjectCatalog capture(long revision, List<EntityVariantProvider> providers) {
        List<RenderSubjectDescriptor> subjects = new ArrayList<>();
        int skipped = 0;
        for (EntityVariantProvider provider : providers) {
            String baseEntityId = provider.baseEntityId();
            Class<?> baseEntityClass = registeredEntityClass(baseEntityId);
            if (baseEntityClass == null) {
                skipped += provider.variants()
                    .size();
                WikiShot.LOG.info(
                    "Skipping variant provider without registered base entity: module={}, baseEntityId={}, provider={}",
                    EntityVariantPortraitModule.ID,
                    baseEntityId,
                    provider.getClass()
                        .getName());
                continue;
            }
            String baseLocalizedName = baseEntityLocalizedName(baseEntityId);
            for (EntityVariantDescriptor variant : provider.variants()) {
                subjects.add(describe(variant, baseEntityClass, baseLocalizedName));
            }
        }
        WikiShot.LOG.info(
            "GUI entity variant catalog captured: module={}, revision={}, providers={}, variants={}, skipped={}",
            EntityVariantPortraitModule.ID,
            revision,
            providers.size(),
            subjects.size(),
            skipped);
        return new SubjectCatalog(revision, subjects);
    }

    private static RenderSubjectDescriptor describe(EntityVariantDescriptor variant, Class<?> baseEntityClass,
        String baseLocalizedName) {
        String variantLocalizedName = variantLocalizedName(variant);
        String localizedName = I18n.format("gui.wikishot.variant.subject", baseLocalizedName, variantLocalizedName);
        String fallbackName = variant.baseEntityId() + " " + variant.englishName();
        List<String> aliases = new ArrayList<>(variant.searchAliases());
        aliases.add(variant.subjectId());
        aliases.add(variant.exportFileStem());
        aliases.add(baseLocalizedName);
        aliases.add(variantLocalizedName);
        aliases.add(baseEntityClass.getSimpleName());
        return new RenderSubjectDescriptor(
            variant.subjectId(),
            localizedName,
            fallbackName,
            inferModId(variant.baseEntityId()),
            baseEntityClass.getName(),
            variant.englishName(),
            variant.chineseName(),
            aliases,
            variant.tags());
    }

    private static Class<?> registeredEntityClass(String baseEntityId) {
        Object registered = EntityList.stringToClassMapping.get(baseEntityId);
        if (!(registered instanceof Class)) return null;
        Class<?> entityClass = (Class<?>) registered;
        return Entity.class.isAssignableFrom(entityClass) ? entityClass : null;
    }

    private static String variantLocalizedName(EntityVariantDescriptor variant) {
        String key = ("gui.wikishot.variant." + variant.baseEntityId() + "." + variant.variantId())
            .toLowerCase(Locale.ROOT);
        String translated = I18n.format(key);
        if (!translated.equals(key) && !translated.trim()
            .isEmpty()) {
            return translated;
        }
        boolean chinese = isCurrentLanguage("zh_CN") && !variant.chineseName()
            .isEmpty();
        return chinese ? variant.chineseName() : variant.englishName();
    }

    private static String baseEntityLocalizedName(String baseEntityId) {
        String key = "entity." + baseEntityId + ".name";
        String translated = I18n.format(key);
        if (!translated.equals(key) && !translated.trim()
            .isEmpty()) {
            return translated;
        }
        return baseEntityId;
    }

    private static boolean isCurrentLanguage(String language) {
        String current = FMLCommonHandler.instance()
            .getCurrentLanguage();
        return current != null && current.equalsIgnoreCase(language);
    }

    private static String inferModId(String baseEntityId) {
        int colon = baseEntityId.indexOf(':');
        int dot = baseEntityId.indexOf('.');
        int delimiter = colon >= 0 && dot >= 0 ? Math.min(colon, dot) : Math.max(colon, dot);
        return delimiter > 0 ? baseEntityId.substring(0, delimiter) : "minecraft";
    }
}

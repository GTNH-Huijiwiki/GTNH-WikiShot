package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.resources.I18n;

import cpw.mods.fml.common.FMLCommonHandler;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectCatalog;

/**
 * Builds the effect lab's GUI metadata without activating anything.
 *
 * <p>
 * Nothing here places a block, builds a world or touches a renderer: a catalog snapshot is taken every time the
 * browser refreshes, and activating three multiblock effects on every refresh would be absurd. The only thing it
 * asks each provider is the cheap {@link MultiblockEffectProvider#unavailableReason()} question, so a subject
 * whose mod is missing can say so in its own row instead of disappearing.
 * </p>
 */
final class MultiblockEffectSubjectCatalog {

    private MultiblockEffectSubjectCatalog() {}

    static SubjectCatalog capture(long revision, List<MultiblockEffectProvider> providers) {
        List<RenderSubjectDescriptor> subjects = new ArrayList<>();
        int unavailable = 0;
        for (MultiblockEffectProvider provider : providers) {
            MultiblockEffectDescriptor descriptor = provider.descriptor();
            String reason;
            try {
                reason = provider.unavailableReason();
            } catch (RuntimeException | LinkageError failure) {
                reason = failure.getClass()
                    .getSimpleName() + ": "
                    + failure.getMessage();
                WikiShot.LOG.error(
                    "GT multiblock effect availability check failed: module={}, subject={}, stage=catalog, "
                        + "provider={}",
                    MultiblockEffectLabModule.ID,
                    descriptor.subjectId(),
                    provider.getClass()
                        .getName(),
                    failure);
            }
            if (reason != null) unavailable++;
            subjects.add(describe(descriptor, reason));
        }
        WikiShot.LOG.info(
            "GUI multiblock effect catalog captured: module={}, revision={}, subjects={}, unavailable={}",
            MultiblockEffectLabModule.ID,
            revision,
            subjects.size(),
            unavailable);
        return new SubjectCatalog(revision, subjects);
    }

    private static RenderSubjectDescriptor describe(MultiblockEffectDescriptor descriptor, String unavailableReason) {
        String baseName = localizedName(descriptor);
        String localized = unavailableReason == null ? baseName
            : I18n.format("gui.wikishot.multiblock_effect.subject_unavailable", baseName);
        List<String> aliases = new ArrayList<>(descriptor.searchAliases());
        aliases.add(descriptor.subjectId());
        aliases.add(descriptor.exportFileStem());
        aliases.add(descriptor.englishName());
        if (!descriptor.chineseName()
            .isEmpty()) {
            aliases.add(descriptor.chineseName());
        }
        List<String> tags = new ArrayList<>(descriptor.tags());
        if (unavailableReason != null) tags.add("unavailable");
        return new RenderSubjectDescriptor(
            descriptor.subjectId(),
            localized,
            descriptor.englishName(),
            descriptor.modId(),
            // The effect carrier, not the controller: it is the object whose renderer actually draws the frame,
            // so it is what the debug drawer should name when a preview comes out empty.
            descriptor.effectTileEntityClassName(),
            descriptor.englishName(),
            descriptor.chineseName(),
            aliases,
            tags);
    }

    private static String localizedName(MultiblockEffectDescriptor descriptor) {
        String key = ("gui.wikishot.multiblock_effect." + descriptor.subjectId()
            .replace('/', '.')).toLowerCase(Locale.ROOT);
        String translated = I18n.format(key);
        if (!translated.equals(key) && !translated.trim()
            .isEmpty()) {
            return translated;
        }
        boolean chinese = isCurrentLanguage("zh_CN") && !descriptor.chineseName()
            .isEmpty();
        return chinese ? descriptor.chineseName() : descriptor.englishName();
    }

    private static boolean isCurrentLanguage(String language) {
        String current = FMLCommonHandler.instance()
            .getCurrentLanguage();
        return current != null && current.equalsIgnoreCase(language);
    }
}

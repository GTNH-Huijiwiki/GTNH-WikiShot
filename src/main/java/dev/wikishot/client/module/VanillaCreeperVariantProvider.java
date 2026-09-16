package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.monster.EntityCreeper;

/**
 * Normal and charged creeper.
 *
 * <p>
 * This is the only variant in the module without a usable native setter. {@code EntityCreeper} exposes the public
 * reader {@code getPowered()} but no writer: the single place vanilla sets the flag is
 * {@code onStruckByLightning(EntityLightningBolt)}, which first calls
 * {@code super.onStruckByLightning(...)} and therefore sets the entity on fire and applies lightning damage. A
 * portrait must not trigger world events, so that method cannot be used and the DataWatcher field is written
 * directly through the public {@code Entity#getDataWatcher()} / {@code DataWatcher#updateObject(int, Object)}
 * API — no reflection, no private field access.
 * </p>
 *
 * <p>
 * Source evidence for the index and type, verified against the decompiled 1.7.10 {@code EntityCreeper}:
 * </p>
 *
 * <ul>
 * <li>{@code entityInit()} registers {@code dataWatcher.addObject(17, Byte.valueOf((byte) 0))} — index 17, Byte.</li>
 * <li>{@code getPowered()} returns {@code dataWatcher.getWatchableObjectByte(17) == 1}.</li>
 * <li>{@code onStruckByLightning} writes {@code dataWatcher.updateObject(17, Byte.valueOf((byte) 1))}.</li>
 * <li>{@code readEntityFromNBT} writes the same index from the {@code "powered"} boolean tag.</li>
 * </ul>
 *
 * <p>
 * The charged aura is a second render pass in {@code RenderCreeper.shouldRenderPass}. Its texture scroll is
 * {@code (ticksExisted + partialTicks) * 0.01F}; the portrait session freezes {@code ticksExisted} to a constant
 * and renders at partial tick 0, so the aura is deterministic and needs no world tick. Fuse state
 * (DataWatcher 16) and the swelling/exploding animation are behaviour and are deliberately untouched.
 * </p>
 */
public final class VanillaCreeperVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Creeper";
    /** DataWatcher index of the vanilla "powered" flag; see the class comment for the source evidence. */
    private static final int POWERED_DATA_WATCHER_INDEX = 17;

    private final Map<String, Boolean> poweredByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaCreeperVariantProvider() {
        List<EntityVariantDescriptor> forms = new ArrayList<>();
        forms.add(form(false, "normal", "Creeper", "苦力怕", "爬行者", "green", "普通"));
        forms.add(form(true, "charged", "Charged Creeper", "高压苦力怕", "高压爬行者", "powered", "lightning", "闪电", "带电"));
        this.variants = Collections.unmodifiableList(forms);
    }

    @Override
    public String baseEntityId() {
        return BASE_ENTITY_ID;
    }

    @Override
    public List<EntityVariantDescriptor> variants() {
        return variants;
    }

    @Override
    public void apply(EntityVariantDescriptor variant, Entity entity) {
        Boolean powered = poweredByVariantId.get(variant.variantId());
        if (powered == null) throw new IllegalArgumentException("Unknown creeper variant: " + variant.variantId());
        EntityCreeper creeper = VariantStateCheck.requireEntity(variant, EntityCreeper.class, entity);
        creeper.getDataWatcher()
            .updateObject(POWERED_DATA_WATCHER_INDEX, Byte.valueOf((byte) (powered.booleanValue() ? 1 : 0)));
        VariantStateCheck.requireState(variant, "powered", powered.booleanValue(), creeper.getPowered());
    }

    private EntityVariantDescriptor form(boolean powered, String variantId, String englishName, String chineseName,
        String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(englishName, chineseName, variantId, BASE_ENTITY_ID, "creeper", "苦力怕", "爬行者"));
        // Positive flags only; a "powered false" alias would make the plain creeper match a "powered" search.
        if (powered) aliases.add("powered");
        aliases.addAll(Arrays.asList(extraAliases));
        List<String> tags = new ArrayList<>(Arrays.asList("living", "vanilla", "variant", "creeper", "hostile"));
        tags.add(powered ? "charged" : "normal");
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        poweredByVariantId.put(descriptor.variantId(), Boolean.valueOf(powered));
        return descriptor;
    }
}

package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityWolf;

/**
 * Wild, angry and the sixteen tamed collar colours.
 *
 * <p>
 * Three public setters, all verified against the decompiled 1.7.10 {@code EntityWolf} / {@code EntityTameable}:
 * </p>
 *
 * <ul>
 * <li>{@code setTamed(boolean)} flips bit {@code 0x04} of DataWatcher 16.</li>
 * <li>{@code setAngry(boolean)} flips bit {@code 0x02} of the same DataWatcher 16 byte, so the two are applied in
 * sequence and each one reads back the value the previous call wrote.</li>
 * <li>{@code setCollarColor(int)} stores {@code value & 15} in DataWatcher 20.</li>
 * </ul>
 *
 * <p>
 * {@code RenderWolf.getEntityTexture} resolves tamed first, then angry, then wild, and the collar overlay pass
 * only runs when {@code isTamed()} — so the collar variants must be tamed and the angry variant must stay
 * untamed for the angry texture and tail pose to show. The collar tint is
 * {@code EntitySheep.fleeceColorTable[getCollarColor()]}, which is why {@link VanillaWoolColor} is shared with
 * the sheep provider instead of a second colour table.
 * </p>
 *
 * <p>
 * Taming also changes the wolf's <em>pose</em>, which is why health has to be handled explicitly.
 * {@code ModelWolf} takes its tail angle from {@code RenderWolf.handleRotationFloat} ->
 * {@code EntityWolf#getTailRotation()}, and for a tamed wolf that is
 * {@code (0.55F - (20.0F - dataWatcher.getWatchableObjectFloat(18)) * 0.02F) * PI} — a function of DataWatcher
 * 18, a display-only copy of the health which vanilla refreshes in {@code updateAITick()}. A portrait never
 * ticks, so that copy keeps whatever it was born with:
 * </p>
 *
 * <ul>
 * <li>{@code EntityLivingBase.entityInit()} registers health as DataWatcher 6 with the placeholder {@code 1.0F}.</li>
 * <li>{@code EntityWolf.entityInit()} runs straight after and registers
 * {@code addObject(18, new Float(this.getHealth()))}, so DataWatcher 18 is frozen at that placeholder
 * {@code 1.0F}.</li>
 * <li>Only later does the {@code EntityLivingBase} constructor call {@code applyEntityAttributes()} and
 * {@code setHealth(getMaxHealth())}, which updates DataWatcher 6 but never DataWatcher 18.</li>
 * <li>{@code setTamed(true)} raises the max-health attribute from 8 to 20 and touches neither value.</li>
 * </ul>
 *
 * <p>
 * Left alone, every tamed wolf would therefore render at {@code (0.55 - 19 * 0.02) * PI} = 0.53 rad instead of
 * {@code 0.55 * PI} = 1.73 rad — a drooping, wounded-looking tail. The provider refills the health after
 * {@code setTamed} (the order matters, because {@code setHealth} clamps to the current maximum) and mirrors it
 * into DataWatcher 18 through the public {@code Entity#getDataWatcher()} API, exactly as {@code updateAITick()}
 * would, minus the tick. Both values are re-read afterwards. The untamed variants take the same path even though
 * {@code getTailRotation()} ignores DataWatcher 18 for them, so the invariant "DataWatcher 18 mirrors the real
 * health" holds for every wolf portrait.
 * </p>
 *
 * <p>
 * No owner is bound. {@code EntityTameable} keeps the owner name in DataWatcher 17 as a plain string which stays
 * empty; nothing in {@code RenderWolf} or {@code ModelWolf} reads it, and {@code getOwner()} would only return
 * null. Sitting, custom names and the wet-shake animation (DataWatcher 19, default 0) are untouched, so
 * {@code RenderWolf.shouldRenderPass} never enters the shaking branch and the pose stays deterministic.
 * </p>
 */
public final class VanillaWolfVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Wolf";
    private static final String TAMED_VARIANT_PREFIX = "tamed_";
    /** DataWatcher index of the wolf's display-only health copy; see the class comment for the source evidence. */
    private static final int DISPLAY_HEALTH_DATA_WATCHER_INDEX = 18;

    private final Map<String, WolfForm> formsByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaWolfVariantProvider() {
        List<EntityVariantDescriptor> wolves = new ArrayList<>();
        wolves.add(wild());
        wolves.add(angry());
        for (VanillaWoolColor color : VanillaWoolColor.VALUES) {
            wolves.add(tamed(color));
        }
        this.variants = Collections.unmodifiableList(wolves);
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
        WolfForm form = formsByVariantId.get(variant.variantId());
        if (form == null) throw new IllegalArgumentException("Unknown wolf variant: " + variant.variantId());
        EntityWolf wolf = VariantStateCheck.requireEntity(variant, EntityWolf.class, entity);
        wolf.setTamed(form.tamed);
        wolf.setAngry(form.angry);
        wolf.setCollarColor(form.collarColor);
        // Health must be refilled after setTamed, because setTamed is what raises the max-health attribute and
        // setHealth clamps to the current maximum.
        wolf.setHealth(wolf.getMaxHealth());
        wolf.getDataWatcher()
            .updateObject(DISPLAY_HEALTH_DATA_WATCHER_INDEX, Float.valueOf(wolf.getHealth()));
        VariantStateCheck.requireState(variant, "tamed", form.tamed, wolf.isTamed());
        VariantStateCheck.requireState(variant, "angry", form.angry, wolf.isAngry());
        VariantStateCheck.requireState(variant, "collarColor", form.collarColor, wolf.getCollarColor());
        VariantStateCheck.requireState(variant, "health", wolf.getMaxHealth(), wolf.getHealth());
        VariantStateCheck.requireState(
            variant,
            "displayHealth",
            wolf.getHealth(),
            wolf.getDataWatcher()
                .getWatchableObjectFloat(DISPLAY_HEALTH_DATA_WATCHER_INDEX));
    }

    private EntityVariantDescriptor wild() {
        // The vanilla default collar is BlockColored.func_150032_b(1) = ~1 & 15 = 14 (red in wool order). It is
        // invisible while untamed, but it is still written so an untamed portrait cannot inherit a stale value.
        return register(
            "wild",
            "Wild Wolf",
            "野生狼",
            new WolfForm(false, false, 14),
            Arrays.asList("wolf", "狼", "untamed", "野生", "野狼"),
            Arrays.asList("living", "vanilla", "variant", "wolf", "wild"));
    }

    private EntityVariantDescriptor angry() {
        return register(
            "angry",
            "Angry Wolf",
            "愤怒狼",
            new WolfForm(false, true, 14),
            Arrays.asList("wolf", "狼", "angry", "愤怒", "生气", "hostile", "untamed", "野生"),
            Arrays.asList("living", "vanilla", "variant", "wolf", "wild", "angry"));
    }

    private EntityVariantDescriptor tamed(VanillaWoolColor color) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                "wolf",
                "狼",
                "dog",
                "狗",
                "tamed",
                "驯服",
                "collar",
                "项圈",
                color.englishName,
                color.chineseName,
                color.id,
                "collar " + color.index,
                "项圈 " + color.index));
        aliases.addAll(color.extraAliases());
        return register(
            TAMED_VARIANT_PREFIX + color.id,
            "Tamed Wolf, " + color.englishName + " Collar",
            "驯服狼，" + color.chineseName + "项圈",
            new WolfForm(true, false, color.index),
            aliases,
            Arrays.asList("living", "vanilla", "variant", "wolf", "tamed", "collar", "color"));
    }

    private EntityVariantDescriptor register(String variantId, String englishName, String chineseName, WolfForm form,
        List<String> extraAliases, List<String> tags) {
        List<String> aliases = new ArrayList<>(Arrays.asList(englishName, chineseName, variantId, BASE_ENTITY_ID));
        aliases.addAll(extraAliases);
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        formsByVariantId.put(descriptor.variantId(), form);
        return descriptor;
    }

    /** The three independent vanilla wolf appearance values. */
    private static final class WolfForm {

        private final boolean tamed;
        private final boolean angry;
        private final int collarColor;

        private WolfForm(boolean tamed, boolean angry, int collarColor) {
            this.tamed = tamed;
            this.angry = angry;
            this.collarColor = collarColor;
        }
    }
}

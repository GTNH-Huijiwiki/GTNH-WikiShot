package dev.wikishot.client.module;

import net.minecraft.entity.Entity;

/**
 * Post-application verification shared by every variant provider.
 *
 * <p>
 * A variant is only trustworthy when the entity actually reports the value that was written. Every provider
 * re-reads through the public getter immediately after applying, so a silently ignored setter, a clamped value or
 * a mod-patched entity fails loudly at open time instead of producing a wrong portrait.
 * </p>
 */
final class VariantStateCheck {

    private VariantStateCheck() {}

    /** Verifies the applied entity type before any cast. */
    static <T> T requireEntity(EntityVariantDescriptor variant, Class<T> expectedType, Entity entity) {
        if (expectedType.isInstance(entity)) return expectedType.cast(entity);
        throw new IllegalStateException(
            "Entity variant requires a different entity type: base=" + variant.baseEntityId()
                + ", variant="
                + variant.variantId()
                + ", expected="
                + expectedType.getName()
                + ", actual="
                + (entity == null ? "null"
                    : entity.getClass()
                        .getName()));
    }

    static void requireState(EntityVariantDescriptor variant, String field, Object expected, Object actual) {
        if (expected == null ? actual == null : expected.equals(actual)) return;
        throw new IllegalStateException(
            "Entity variant state did not apply: base=" + variant.baseEntityId()
                + ", variant="
                + variant.variantId()
                + ", field="
                + field
                + ", expected="
                + expected
                + ", actual="
                + actual);
    }

    static void requireState(EntityVariantDescriptor variant, String field, int expected, int actual) {
        requireState(variant, field, Integer.valueOf(expected), Integer.valueOf(actual));
    }

    static void requireState(EntityVariantDescriptor variant, String field, boolean expected, boolean actual) {
        requireState(variant, field, Boolean.valueOf(expected), Boolean.valueOf(actual));
    }

    /**
     * Exact comparison on purpose: every float a provider verifies is a value it copied verbatim, never a
     * computed one, so any difference means the write did not take effect.
     */
    static void requireState(EntityVariantDescriptor variant, String field, float expected, float actual) {
        requireState(variant, field, Float.valueOf(expected), Float.valueOf(actual));
    }
}

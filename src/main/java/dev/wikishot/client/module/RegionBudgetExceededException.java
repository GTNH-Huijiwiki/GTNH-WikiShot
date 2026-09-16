package dev.wikishot.client.module;

/**
 * Thrown when a region import is refused by a hard budget limit, as opposed to failing for any other reason.
 *
 * <p>
 * The distinction matters to the caller. A budget breach is a request the user can fix by shrinking the
 * selection, and is reported as a rejection; an unloaded chunk, an out-of-range Y span or a misbehaving block is
 * a failure, and is reported as one. Catching {@link RuntimeException} and calling everything a rejection would
 * tell the user to shrink a selection that was never too large.
 * </p>
 *
 * <p>
 * Extends {@link IllegalArgumentException} so existing callers that only catch {@code RuntimeException} keep
 * working unchanged.
 * </p>
 */
final class RegionBudgetExceededException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    RegionBudgetExceededException(String message) {
        super(message);
    }
}

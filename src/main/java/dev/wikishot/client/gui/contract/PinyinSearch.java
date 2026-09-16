package dev.wikishot.client.gui.contract;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.wikishot.WikiShot;

/**
 * Optional pinyin matching for Chinese subject names, delegated to the pack's own pinyin search mod.
 *
 * <h2>What this does and deliberately does not do</h2>
 *
 * <p>
 * It does <em>not</em> transliterate anything. Pinyin is a large problem — polyphonic characters, fuzzy
 * phoneme pairs, abbreviation rules — and the pack already ships a mod that solves it for NEI's search box:
 * {@code NeverEnoughCharacters-Rework} ({@code nech}), which shades the {@code PinIn} library and its
 * dictionary. WikiShot reaches that mod's own published entry point so the two search boxes agree, and carries
 * no pinyin data of its own.
 * </p>
 *
 * <h2>The call this mirrors</h2>
 *
 * <p>
 * {@code NechSearchParserProvider}, the mod's NEI integration, filters a stack with exactly:
 * </p>
 *
 * <pre>
 * Match.contains(
 *     stack.getDisplayName()
 *         .toLowerCase(Locale.ROOT),
 *     query)
 * </pre>
 *
 * <p>
 * — text first, query second, text lower-cased with {@code Locale.ROOT}, and
 * {@code NechSearchParserProvider.getPrefix()} returns {@code 0}, meaning the mod applies to plain queries
 * rather than to a prefixed search mode. {@code com.asdflj.nech.API} is the public wrapper over that same
 * {@code Match}, so this class calls {@code API.INSTANCE.contains(text, query)} and lower-cases the text the
 * same way. WikiShot's own search normalises its terms with {@code Locale.ROOT} already, so both sides match
 * NEI's behaviour.
 * </p>
 *
 * <h2>Optional, cached, and quiet</h2>
 *
 * <p>
 * The mod is optional. Resolution happens once, in a static initialiser that cannot throw; a missing mod, an
 * incompatible signature or any other failure leaves {@link #AVAILABLE} false, is logged exactly once, and
 * every caller falls back to WikiShot's ordinary substring search. Nothing here is resolved per frame, per row
 * or per character.
 * </p>
 *
 * <h2>Runtime circuit breaker</h2>
 *
 * <p>
 * Resolving the method proves the signature, not that calling it works. If the call itself starts throwing —
 * a shaded dependency that failed to initialise, a dictionary that could not be read, a mod reloaded
 * underneath us — then without a breaker every candidate, every name and every keystroke would keep repeating
 * the same doomed reflective call, several thousand times a second, for the rest of the session.
 * </p>
 *
 * <p>
 * So the first failing call trips {@link #RUNTIME_ENABLED} once, for this client session: that call returns
 * false and the caller keeps the substring answer it already had, one WARN is written, and every later
 * {@link #matches} returns false before reaching the mod at all. The two failure modes stay distinguishable in
 * the log — a missing or mismatched mod is one INFO from resolution, a matcher that broke while running is one
 * WARN from here. A successful call changes nothing, and an honest "no match" is not a failure.
 * </p>
 *
 * <p>
 * No pinyin index is built, because the mod's matcher takes the text directly and keeps its own cache of the
 * parsed query. What <em>is</em> cached is the cheap part: whether a given name contains any CJK at all, and
 * its lower-cased form. That cache is keyed by the name string itself, so a catalog that hands out a new name
 * — a re-imported region, a renamed subject, a bumped {@code contentRevision} — produces a different key and
 * cannot reuse a stale entry. It holds only Strings: never a world, TileEntity or entity.
 * </p>
 */
final class PinyinSearch {

    /** The mod's published wrapper over its own {@code Match} utility. */
    static final String API_CLASS = "com.asdflj.nech.API";
    /** True when the hook resolved; false means every query falls back to plain substring search. */
    static final boolean AVAILABLE;

    private static final Object API_INSTANCE;
    private static final Method CONTAINS;
    /**
     * The runtime half of the gate: true while the resolved matcher is still trusted.
     *
     * <p>
     * An {@code AtomicBoolean} rather than a plain field because the trip has to happen exactly once even if
     * two threads fail simultaneously. {@code compareAndSet(true, false)} elects a single winner to write the
     * log; every loser simply returns. Reading it is one volatile read per name, which is the same cost as the
     * plain field it replaces.
     * </p>
     */
    private static final AtomicBoolean RUNTIME_ENABLED = new AtomicBoolean(false);
    /** The single call into the mod, behind an interface so a regression can substitute a failing matcher. */
    private static volatile Matcher matcher;
    /**
     * Sentinel for "this name has no CJK, so pinyin can never add a match". Compared by identity, so it can
     * never collide with a real lower-cased name.
     */
    private static final String NO_CJK = new String("wikishot:no-cjk");
    private static final int MAX_CACHED_NAMES = 4_096;

    private static final Map<String, String> PREPARED = Collections
        .synchronizedMap(new LinkedHashMap<String, String>(256, 0.75F, true) {

            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > MAX_CACHED_NAMES;
            }
        });

    static {
        Object instance = null;
        Method contains = null;
        String failure = null;
        try {
            Class<?> api = Class.forName(API_CLASS);
            instance = api.getField("INSTANCE")
                .get(null);
            // The (String, CharSequence) overload is the one the mod's own NEI filter calls.
            contains = api.getMethod("contains", String.class, CharSequence.class);
            if (instance == null) failure = "API.INSTANCE was null";
        } catch (ClassNotFoundException absent) {
            failure = "not installed";
        } catch (RuntimeException | ReflectiveOperationException | LinkageError mismatch) {
            failure = String.valueOf(mismatch);
        }
        AVAILABLE = failure == null && instance != null && contains != null;
        API_INSTANCE = AVAILABLE ? instance : null;
        CONTAINS = AVAILABLE ? contains : null;
        matcher = AVAILABLE ? PinyinSearch::invokeResolved : null;
        RUNTIME_ENABLED.set(AVAILABLE);
        if (AVAILABLE) {
            WikiShot.LOG.info("Pinyin subject search enabled through {}", API_CLASS);
        } else {
            WikiShot.LOG.info(
                "Pinyin subject search unavailable ({}); Chinese names still match by substring, "
                    + "English name, id, class and aliases",
                failure);
        }
    }

    private PinyinSearch() {}

    /**
     * Whether {@code term} matches any of the subject's Chinese-bearing names by pinyin.
     *
     * <p>
     * Additive only: the caller has already tried its ordinary substring match, and this answers "is there
     * nevertheless a pinyin reason to keep this subject". It never rejects anything, so existing matching
     * behaviour and result ordering are untouched.
     * </p>
     */
    static boolean matches(RenderSubjectDescriptor subject, String term) {
        // RUNTIME_ENABLED covers AVAILABLE: it starts as AVAILABLE and only ever goes false.
        if (!RUNTIME_ENABLED.get() || subject == null || term == null || term.isEmpty()) return false;
        return matchesName(subject.chineseName, term) || matchesName(subject.localizedName, term)
            || matchesName(subject.fallbackName, term);
    }

    private static boolean matchesName(String name, String term) {
        String prepared = prepare(name);
        // Identity comparison: NO_CJK is a private instance, so no real name can be mistaken for it.
        if (prepared == null || prepared == NO_CJK) return false;
        // Re-checked per name, not just per subject: a sibling name must not repeat a call that just
        // tripped the breaker inside this very matches(...) invocation.
        if (!RUNTIME_ENABLED.get()) return false;
        Matcher active = matcher;
        if (active == null) return false;
        try {
            return active.contains(prepared, term);
        } catch (RuntimeException | ReflectiveOperationException | LinkageError failure) {
            // A matcher that throws must not take the search box down with it. This call falls back to the
            // substring result the caller already computed, and the breaker stops the next few thousand.
            trip(failure);
            return false;
        }
    }

    /** The resolved reflective call. Separate from {@link #matchesName} only so it can be substituted. */
    private static boolean invokeResolved(String text, String term) throws ReflectiveOperationException {
        return Boolean.TRUE.equals(CONTAINS.invoke(API_INSTANCE, text, term));
    }

    /**
     * Disables pinyin matching for the rest of this client session, logging exactly once.
     *
     * <p>
     * The {@code compareAndSet} is the whole concurrency story: whichever thread flips true to false owns the
     * log line, and any thread that arrives later — or at the same instant — sees false and returns without
     * writing anything. The name cache is deliberately left alone; the breaker's job is to stop reflective
     * calls, not to throw away work that is still correct.
     * </p>
     */
    private static void trip(Throwable failure) {
        if (!RUNTIME_ENABLED.compareAndSet(true, false)) return;
        try {
            Throwable reported = unwrap(failure);
            WikiShot.LOG.warn(
                "Pinyin subject search disabled for this session: {} threw {} ({}). Chinese names still match "
                    + "by substring, English name, id, class and aliases.",
                API_CLASS,
                reported.getClass()
                    .getName(),
                String.valueOf(reported.getMessage()),
                reported);
        } catch (RuntimeException | LinkageError unloggable) {
            // Reporting a failure must not become a second failure. The breaker has already tripped, which is
            // the part that matters.
        }
    }

    /**
     * The exception worth reporting: a reflective call wraps whatever the mod threw, and the wrapper's own
     * class and message say nothing useful.
     */
    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof InvocationTargetException) {
            Throwable cause = failure.getCause();
            if (cause != null) return cause;
        }
        return failure;
    }

    /**
     * The lower-cased form of a name, or {@link #NO_CJK} when pinyin cannot possibly help.
     *
     * <p>
     * The CJK test is what keeps an all-English catalog from paying for the matcher at all: without a Han
     * character there is nothing for pinyin to match, so the call is skipped rather than made and discarded.
     * </p>
     */
    private static String prepare(String name) {
        if (name == null || name.isEmpty()) return null;
        String cached = PREPARED.get(name);
        if (cached != null) return cached;
        String prepared = hasHan(name) ? name.toLowerCase(Locale.ROOT) : NO_CJK;
        PREPARED.put(name, prepared);
        return prepared;
    }

    /** True when the text contains a CJK ideograph, including the extension blocks used by rarer names. */
    private static boolean hasHan(String text) {
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            // CJK Unified Ideographs, then Extension A. Numeric bounds on purpose: the formatter
            // rewrites unicode escapes into literal characters, and a bare ideograph in a comparison
            // reads as sample data rather than as a block boundary.
            if (character >= 0x4E00 && character <= 0x9FFF) return true;
            if (character >= 0x3400 && character <= 0x4DBF) return true;
            if (Character.isHighSurrogate(character)) {
                int codePoint = text.codePointAt(index);
                if (codePoint >= 0x20000 && codePoint <= 0x3FFFF) return true;
            }
        }
        return false;
    }

    /** The one call into the mod. Package-private so a regression can drive the breaker without one. */
    interface Matcher {

        boolean contains(String text, String term) throws ReflectiveOperationException;
    }

    /** Visible for the regressions: whether pinyin matching is still armed. */
    static boolean runtimeEnabledForTesting() {
        return RUNTIME_ENABLED.get();
    }

    /** Visible for the regressions: the matcher currently installed, so a test can put the real one back. */
    static Matcher matcherForTesting() {
        return matcher;
    }

    /**
     * Visible for the regressions: installs a matcher and re-arms the breaker.
     *
     * <p>
     * Passing {@code null} models "the mod was never resolved"; any other value models a resolved matcher,
     * armed and ready to be tripped.
     * </p>
     */
    static void installMatcherForTesting(Matcher replacement) {
        matcher = replacement;
        RUNTIME_ENABLED.set(replacement != null);
    }

    /** Visible for the regressions: drops the name cache so a test can observe a fresh decision. */
    static void clearCacheForTesting() {
        PREPARED.clear();
    }

    /** Visible for the regressions: how many distinct names the cache currently holds. */
    static int cachedNameCount() {
        return PREPARED.size();
    }
}

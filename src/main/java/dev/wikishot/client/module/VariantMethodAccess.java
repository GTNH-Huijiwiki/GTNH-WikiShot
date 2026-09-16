package dev.wikishot.client.module;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import dev.wikishot.WikiShot;

/**
 * Single controlled entry point for the few 1.7.10 variant setters which are not public.
 *
 * <p>
 * Resolution is lazy and never throws while the mod is being constructed: a missing method only fails the one
 * variant which needs it, and the reason is logged once. Both the MCP (development) and SRG (packaged runtime)
 * names are attempted, so no DataWatcher id or field layout has to be hard-coded anywhere.
 * </p>
 */
final class VariantMethodAccess {

    private final Class<?> owner;
    private final String mcpName;
    private final String srgName;
    private final Class<?>[] parameterTypes;
    private Method method;
    private String failure = "";
    private boolean resolved;

    VariantMethodAccess(Class<?> owner, String mcpName, String srgName, Class<?>... parameterTypes) {
        this.owner = owner;
        this.mcpName = mcpName;
        this.srgName = srgName;
        this.parameterTypes = parameterTypes.clone();
    }

    /** Invokes the method, or throws a readable IllegalStateException when it could not be resolved. */
    void invoke(Object target, Object... arguments) throws Exception {
        Method resolvedMethod = resolve();
        if (resolvedMethod == null) throw new IllegalStateException(failure);
        try {
            resolvedMethod.invoke(target, arguments);
        } catch (InvocationTargetException invocationFailure) {
            Throwable cause = invocationFailure.getCause();
            if (cause instanceof Exception checked) throw checked;
            if (cause instanceof Error error) throw error;
            throw invocationFailure;
        }
    }

    /** Variant application only runs on the Minecraft render thread, so no extra synchronization is needed. */
    private Method resolve() {
        if (resolved) return method;
        resolved = true;
        for (String candidate : new String[] { mcpName, srgName }) {
            try {
                Method found = owner.getDeclaredMethod(candidate, parameterTypes);
                found.setAccessible(true);
                method = found;
                WikiShot.LOG.info(
                    "Resolved entity variant accessor: owner={}, method={}, mcpName={}, srgName={}",
                    owner.getName(),
                    candidate,
                    mcpName,
                    srgName);
                return method;
            } catch (NoSuchMethodException | RuntimeException attemptFailure) {
                WikiShot.LOG.debug(
                    "Entity variant accessor candidate unavailable: owner={}, candidate={}, error={}",
                    owner.getName(),
                    candidate,
                    attemptFailure.toString());
            }
        }
        failure = "Cannot access " + owner.getName()
            + "#"
            + mcpName
            + "/"
            + srgName
            + "; this variant is unavailable in the current mapping environment";
        WikiShot.LOG.error("Entity variant accessor unresolved: {}", failure);
        return null;
    }
}

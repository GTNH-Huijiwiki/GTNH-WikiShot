package dev.wikishot.client.gui.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Immutable, deterministic module order for the GUI selector. */
public final class RenderModuleRegistry {

    private final List<RenderModule> modules;
    private final Map<String, RenderModule> modulesById;

    public RenderModuleRegistry(List<RenderModule> modules) {
        if (modules == null || modules.isEmpty()) {
            throw new IllegalArgumentException("At least one render module is required");
        }
        List<RenderModule> ordered = new ArrayList<>(modules.size());
        Map<String, RenderModule> indexed = new LinkedHashMap<>();
        for (RenderModule module : modules) {
            if (module == null) throw new IllegalArgumentException("Module list cannot contain null");
            String id = module.descriptor().id;
            if (indexed.put(id, module) != null) {
                throw new IllegalArgumentException("Duplicate render module id: " + id);
            }
            ordered.add(module);
        }
        this.modules = Collections.unmodifiableList(ordered);
        this.modulesById = Collections.unmodifiableMap(indexed);
    }

    public List<RenderModule> modules() {
        return modules;
    }

    public RenderModule find(String moduleId) {
        return modulesById.get(moduleId);
    }
}

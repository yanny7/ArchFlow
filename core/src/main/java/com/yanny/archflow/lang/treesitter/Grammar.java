package com.yanny.archflow.lang.treesitter;

import org.treesitter.TSLanguage;
import org.treesitter.TSQuery;

import java.util.HashMap;
import java.util.Map;

public final class Grammar {
    public final TSLanguage language;
    public final TSQuery query;
    final String[] captures;
    private final Map<String, Integer> fields = new HashMap<>();

    public Grammar(TSLanguage language, String query) {
        this.language = language;
        this.query = new TSQuery(language, query);
        captures = new String[this.query.getCaptureCount()];
        for (int i = 0; i < captures.length; i++) {
            captures[i] = this.query.getCaptureNameForId(i);
        }
    }

    int field(String name) {
        return fields.computeIfAbsent(name, language::fieldIdForName);
    }
}

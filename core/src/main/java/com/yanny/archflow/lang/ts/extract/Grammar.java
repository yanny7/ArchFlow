package com.yanny.archflow.lang.ts.extract;

import org.treesitter.TSLanguage;
import org.treesitter.TSQuery;

import java.util.HashMap;
import java.util.Map;

final class Grammar {
    final TSLanguage language;
    final TSQuery query;
    final String[] captures;
    private final Map<String, Integer> fields = new HashMap<>();

    Grammar(TSLanguage language, String query) {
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

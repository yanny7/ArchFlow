package com.yanny.archflow.history;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public record Sources(List<String> paths, String project, Map<String, String> scenario) {
    public Sources {
        paths = List.copyOf(paths);
        scenario = Collections.unmodifiableMap(new TreeMap<>(scenario));
    }

    public static Sources of(List<String> paths) {
        return new Sources(paths, null, Map.of());
    }
}

package com.yanny.archflow.lang;

import java.util.List;
import java.util.function.Predicate;

public record SourceSet(List<String> prefixes, Predicate<String> contains) {
    public SourceSet {
        prefixes = List.copyOf(prefixes);
    }
}

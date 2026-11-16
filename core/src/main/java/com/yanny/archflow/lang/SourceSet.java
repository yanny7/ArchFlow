package com.yanny.archflow.lang;

import java.util.List;
import java.util.function.UnaryOperator;

public record SourceSet(List<String> prefixes, UnaryOperator<List<String>> select) {
    public SourceSet {
        prefixes = List.copyOf(prefixes);
    }
}

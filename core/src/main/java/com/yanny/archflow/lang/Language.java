package com.yanny.archflow.lang;

import com.yanny.archflow.model.Model;

import java.util.List;

public interface Language<F> {
    List<String> extensions();

    F extract(String path, String text);

    Model link(List<F> facts);

    boolean isTest(String path);

    default boolean accepts(String path) {
        return extensions().stream().anyMatch(path::endsWith);
    }
}

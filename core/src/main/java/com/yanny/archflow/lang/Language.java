package com.yanny.archflow.lang;

import com.yanny.archflow.model.Model;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public interface Language<F> {
    List<String> suffixes();

    F extract(String path, String text);

    Model link(List<F> facts);

    boolean isTest(String path);

    default boolean accepts(String path) {
        return suffixes().stream().anyMatch(path::endsWith);
    }

    default String projectSuffix() {
        return null;
    }

    default boolean offersProject(String path, String text) {
        return true;
    }

    default SourceSet project(String path, Map<String, String> scenario, SourceReader reader) throws IOException {
        throw new IOException(path + ": " + getClass().getSimpleName() + " reads no project files");
    }
}

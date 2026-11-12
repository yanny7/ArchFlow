package com.yanny.archflow.lang.java;

import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.java.extract.JavaExtractor;
import com.yanny.archflow.lang.java.facts.FileFacts;
import com.yanny.archflow.lang.java.link.Linker;
import com.yanny.archflow.model.Model;

import java.util.List;
import java.util.Locale;

public final class JavaLanguage implements Language<FileFacts> {
    private final JavaExtractor extractor = new JavaExtractor();

    @Override
    public List<String> extensions() {
        return List.of(".java");
    }

    @Override
    public FileFacts extract(String path, String text) {
        return extractor.extract(path, text);
    }

    @Override
    public Model link(List<FileFacts> facts) {
        return Linker.link(facts);
    }

    @Override
    public boolean isTest(String path) {
        List<String> parts = List.of(path.split("/"));
        int src = parts.indexOf("src");
        return src >= 0 && src + 2 < parts.size() && parts.get(src + 1).toLowerCase(Locale.ROOT).contains("test");
    }
}

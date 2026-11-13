package com.yanny.archflow.lang.ada;

import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.ada.extract.AdaExtractor;
import com.yanny.archflow.lang.ada.facts.AdaFacts;
import com.yanny.archflow.lang.ada.link.AdaLinker;
import com.yanny.archflow.model.Model;

import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class AdaLanguage implements Language<AdaFacts> {
    public static final List<String> EXTENSIONS = List.of(".ads", ".adb");
    private static final Set<String> TEST_DIRECTORIES = Set.of("test", "tests", "testsuite");

    private final AdaExtractor extractor = new AdaExtractor();

    @Override
    public List<String> extensions() {
        return EXTENSIONS;
    }

    @Override
    public AdaFacts extract(String path, String text) {
        return extractor.extract(path, text);
    }

    @Override
    public Model link(List<AdaFacts> facts) {
        return AdaLinker.link(facts);
    }

    @Override
    public boolean isTest(String path) {
        String[] parts = path.toLowerCase(Locale.ROOT).split("/");
        for (int i = 0; i < parts.length - 1; i++) {
            if (TEST_DIRECTORIES.contains(parts[i])) {
                return true;
            }
        }
        String name = parts[parts.length - 1];
        String base = name.substring(0, Math.max(0, name.length() - 4));
        return base.startsWith("test_") || base.endsWith("_test") || base.endsWith("_tests");
    }
}

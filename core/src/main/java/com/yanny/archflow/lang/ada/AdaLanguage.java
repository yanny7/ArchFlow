package com.yanny.archflow.lang.ada;

import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.SourceReader;
import com.yanny.archflow.lang.SourceSet;
import com.yanny.archflow.lang.ada.extract.AdaExtractor;
import com.yanny.archflow.lang.ada.facts.AdaFacts;
import com.yanny.archflow.lang.ada.gpr.GprException;
import com.yanny.archflow.lang.ada.gpr.GprProject;
import com.yanny.archflow.lang.ada.link.AdaLinker;
import com.yanny.archflow.model.Model;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class AdaLanguage implements Language<AdaFacts> {
    private static final List<String> SUFFIXES = List.of(".ads", ".adb");
    private static final Set<String> TEST_DIRECTORIES = Set.of("test", "tests", "testsuite");

    private final AdaExtractor extractor = new AdaExtractor();

    @Override
    public List<String> suffixes() {
        return SUFFIXES;
    }

    @Override
    public String projectSuffix() {
        return ".gpr";
    }

    @Override
    public boolean offersProject(String path, String text) {
        return !GprProject.isAbstract(path, text);
    }

    @Override
    public SourceSet project(String path, Map<String, String> scenario, SourceReader reader) throws IOException {
        try {
            GprProject project = GprProject.load(path, file -> {
                try {
                    return reader.read(file);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, scenario);
            return new SourceSet(project.directories(), project::contains);
        } catch (GprException e) {
            throw new IOException(e.getMessage(), e);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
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

package com.yanny.archflow.lang;

import com.yanny.archflow.lang.ada.AdaLanguage;
import com.yanny.archflow.lang.java.JavaLanguage;
import com.yanny.archflow.lang.ts.TsLanguage;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public final class Languages {
    private static final List<Language<?>> SHARED = all();
    public static final List<String> SUFFIXES = SHARED.stream().flatMap(language -> language.suffixes().stream()).toList();
    public static final List<String> PROJECT_SUFFIXES = SHARED.stream().map(Language::projectSuffix).filter(Objects::nonNull).toList();
    public static final List<String> WATCHED = Stream.concat(SUFFIXES.stream(), PROJECT_SUFFIXES.stream()).toList();

    private Languages() {
    }

    public static List<Language<?>> all() {
        return List.of(new JavaLanguage(), new TsLanguage(), new AdaLanguage());
    }

    public static boolean isTest(String path) {
        return SHARED.stream().filter(language -> language.accepts(path)).findFirst().map(language -> language.isTest(path)).orElse(false);
    }

    public static Language<?> ofProject(String path) {
        return SHARED.stream()
                .filter(language -> language.projectSuffix() != null && path.endsWith(language.projectSuffix()))
                .findFirst()
                .orElse(null);
    }
}

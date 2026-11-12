package com.yanny.archflow.lang;

import com.yanny.archflow.lang.java.JavaLanguage;

import java.util.List;

public final class Languages {
    public static final List<String> EXTENSIONS = all().stream().flatMap(language -> language.extensions().stream()).toList();

    private Languages() {
    }

    public static List<Language<?>> all() {
        return List.of(new JavaLanguage());
    }
}

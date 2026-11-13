package com.yanny.archflow.lang;

import com.yanny.archflow.lang.ada.AdaLanguage;
import com.yanny.archflow.lang.java.JavaLanguage;
import com.yanny.archflow.lang.ts.TsLanguage;

import java.util.List;

public final class Languages {
    private static final List<Language<?>> SHARED = all();
    public static final List<String> EXTENSIONS = SHARED.stream().flatMap(language -> language.extensions().stream()).toList();

    private Languages() {
    }

    public static List<Language<?>> all() {
        return List.of(new JavaLanguage(), new TsLanguage(), new AdaLanguage());
    }

    public static boolean isTest(String path) {
        return SHARED.stream().filter(language -> language.accepts(path)).findFirst().map(language -> language.isTest(path)).orElse(false);
    }
}

package com.yanny.archflow.lang.ts;

import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.ts.extract.TsExtractor;
import com.yanny.archflow.lang.ts.facts.TsFacts;
import com.yanny.archflow.lang.ts.link.TsLinker;
import com.yanny.archflow.model.Model;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class TsLanguage implements Language<TsFacts> {
    private static final Set<String> TEST_DIRECTORIES = Set.of("test", "tests", "__tests__", "__mocks__");
    private static final Pattern TEST_FILE = Pattern.compile(".*\\.(test|spec)\\.[cm]?[jt]sx?$");

    private final TsExtractor extractor = new TsExtractor();

    @Override
    public List<String> extensions() {
        return List.of(".ts", ".tsx", ".js", ".jsx", ".mjs", TsExtractor.PACKAGE_JSON);
    }

    @Override
    public TsFacts extract(String path, String text) {
        return extractor.extract(path, text);
    }

    @Override
    public Model link(List<TsFacts> facts) {
        return TsLinker.link(facts);
    }

    @Override
    public boolean isTest(String path) {
        String[] parts = path.split("/");
        for (int i = 0; i < parts.length - 1; i++) {
            if (TEST_DIRECTORIES.contains(parts[i])) {
                return true;
            }
        }
        return TEST_FILE.matcher(parts[parts.length - 1]).matches();
    }
}

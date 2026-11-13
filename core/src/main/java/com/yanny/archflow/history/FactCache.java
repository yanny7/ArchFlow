package com.yanny.archflow.history;

import com.yanny.archflow.git.SourceFile;
import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.Languages;
import com.yanny.archflow.model.Model;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class FactCache {
    private final List<Extraction<?>> languages = Languages.all().stream().<Extraction<?>>map(Extraction::new).toList();

    Model link(List<SourceFile> files, Progress progress) {
        int total = languages.stream().mapToInt(language -> language.missing(files)).sum();
        int[] done = {0};
        progress.report("Parsing", 0, total);
        languages.forEach(language -> language.extract(files, () -> progress.report("Parsing", ++done[0], total)));
        progress.report("Linking", 0, 0);
        return Model.merge(languages.stream().map(language -> language.link(files)).toList());
    }

    private static final class Extraction<F> {
        private final Language<F> language;
        private final Map<String, F> facts = new HashMap<>();

        Extraction(Language<F> language) {
            this.language = language;
        }

        private static String key(SourceFile file) {
            return file.path() + "@" + file.blobId();
        }

        int missing(List<SourceFile> files) {
            return (int) files.stream().filter(file -> language.accepts(file.path()) && !facts.containsKey(key(file))).count();
        }

        void extract(List<SourceFile> files, Runnable extracted) {
            for (SourceFile file : files) {
                if (language.accepts(file.path()) && !facts.containsKey(key(file))) {
                    facts.put(key(file), language.extract(file.path(), file.content().get()));
                    extracted.run();
                }
            }
        }

        Model link(List<SourceFile> files) {
            return language.link(files.stream()
                    .filter(file -> language.accepts(file.path()))
                    .map(file -> facts.get(key(file)))
                    .toList());
        }
    }
}

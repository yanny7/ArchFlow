package com.yanny.archflow.lang.ts;

import com.yanny.archflow.lang.ts.facts.TsFacts;
import com.yanny.archflow.model.ModelDump;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

final class TsFixtures {
    private TsFixtures() {
    }

    static String dump(String fixture) {
        TsLanguage language = new TsLanguage();
        Path root = root(fixture);
        try (Stream<Path> paths = Files.walk(root)) {
            List<TsFacts> facts = paths.filter(Files::isRegularFile)
                    .map(p -> root.relativize(p).toString().replace(File.separatorChar, '/'))
                    .filter(language::accepts)
                    .sorted()
                    .map(file -> language.extract(file, read(root.resolve(file))))
                    .toList();
            return String.join("\n", ModelDump.dump(language.link(facts)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path root(String fixture) {
        try {
            return Path.of(TsFixtures.class.getResource("/fixtures/ts/" + fixture).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

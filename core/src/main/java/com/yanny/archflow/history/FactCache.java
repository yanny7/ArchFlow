package com.yanny.archflow.history;

import com.yanny.archflow.git.SourceFile;
import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.Languages;
import com.yanny.archflow.model.Model;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public final class FactCache {
    private static final ObjectInputFilter FILTER = ObjectInputFilter.Config.createFilter(
            "com.yanny.archflow.**;java.util.**;java.lang.**;!*");

    private final List<Extraction<?>> languages;

    public FactCache() {
        this(null);
    }

    public FactCache(Path dir) {
        languages = Languages.all().stream().<Extraction<?>>map(language -> new Extraction<>(language, dir)).toList();
    }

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
        private final Path dir;
        private final Map<String, F> facts = new HashMap<>();

        Extraction(Language<F> language, Path dir) {
            this.language = language;
            this.dir = dir == null ? null : dir.resolve(language.getClass().getSimpleName());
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
                    F found = load(file);
                    if (found == null) {
                        found = language.extract(file.path(), file.content().get());
                        store(file, found);
                    }
                    facts.put(key(file), found);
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

        private Path file(SourceFile file) {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-1")
                        .digest((ModelSource.FORMAT + "\n" + key(file)).getBytes(StandardCharsets.UTF_8));
                String name = HexFormat.of().formatHex(hash);
                return dir.resolve(name.substring(0, 2)).resolve(name.substring(2) + ".bin");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        @SuppressWarnings("unchecked")
        private F load(SourceFile source) {
            if (dir == null) {
                return null;
            }
            Path file = file(source);
            if (!Files.isRegularFile(file)) {
                return null;
            }
            try (InputStream in = new BufferedInputStream(Files.newInputStream(file)); ObjectInputStream objects = new ObjectInputStream(in)) {
                objects.setObjectInputFilter(FILTER);
                return (F) objects.readObject();
            } catch (IOException | ClassNotFoundException | ClassCastException e) {
                return null;
            }
        }

        private void store(SourceFile source, F found) {
            if (dir == null || !(found instanceof Serializable)) {
                return;
            }
            Path file = file(source);
            try {
                Files.createDirectories(file.getParent());
                Path temp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
                try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(temp)); ObjectOutputStream objects = new ObjectOutputStream(out)) {
                    objects.writeObject(found);
                }
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                return;
            }
        }
    }
}

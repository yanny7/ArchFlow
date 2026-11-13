package com.yanny.archflow.history;

import com.yanny.archflow.git.GitRepo;
import com.yanny.archflow.git.SourceFile;
import com.yanny.archflow.json.ModelJson;
import com.yanny.archflow.lang.Languages;
import com.yanny.archflow.lang.ada.AdaLanguage;
import com.yanny.archflow.lang.ada.gpr.GprException;
import com.yanny.archflow.lang.ada.gpr.GprProject;
import com.yanny.archflow.model.Model;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public final class ModelSource {
    // Bump on any change to extraction, linking or the model: cached models are never invalidated otherwise.
    public static final int FORMAT = 7;

    private interface Lister {
        List<SourceFile> list(List<String> paths, List<String> extensions) throws IOException;
    }

    private interface Reader {
        String read(String path) throws IOException;
    }

    private final GitRepo git;
    private final Sources sources;
    private final Path cacheDir;
    private final FactCache facts;
    private final Map<String, Model> models = new HashMap<>();

    public ModelSource(GitRepo git, List<String> paths, Path cacheDir) {
        this(git, Sources.of(paths), cacheDir);
    }

    public ModelSource(GitRepo git, Sources sources, Path cacheDir) {
        this(git, sources, cacheDir, new FactCache(cacheDir == null ? null : cacheDir.resolve("facts")));
    }

    public ModelSource(GitRepo git, Sources sources, Path cacheDir, FactCache facts) {
        this.git = git;
        this.sources = sources;
        this.cacheDir = cacheDir;
        this.facts = facts;
    }

    public Model commit(String commit) throws IOException {
        return commit(commit, Progress.NONE);
    }

    public Model commit(String commit, Progress progress) throws IOException {
        Model model = models.get(commit);
        if (model != null) {
            return model;
        }
        Path cached = cacheDir == null ? null : cacheDir.resolve(commit + "-" + cacheKey() + ".json");
        if (cached != null && Files.exists(cached)) {
            model = ModelJson.read(Files.readString(cached));
        } else {
            progress.report("Reading sources", 0, 0);
            model = facts.link(files((paths, extensions) -> git.commitSources(commit, paths, extensions), path -> git.findFile(commit, path)),
                    progress);
            if (cached != null) {
                write(cached, ModelJson.write(model));
            }
        }
        models.put(commit, model);
        return model;
    }

    public Model workingCopy() throws IOException {
        return workingCopy(Progress.NONE);
    }

    public Model workingCopy(Progress progress) throws IOException {
        progress.report("Reading sources", 0, 0);
        return facts.link(files(git::workingCopySources, git::workingFile), progress);
    }

    private List<SourceFile> files(Lister lister, Reader reader) throws IOException {
        if (sources.project() == null) {
            return lister.list(sources.paths(), Languages.EXTENSIONS);
        }
        GprProject project;
        try {
            project = GprProject.load(sources.project(), path -> {
                try {
                    return reader.read(path);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, sources.scenario());
        } catch (GprException e) {
            throw new IOException(e.getMessage(), e);
        }
        List<SourceFile> files = new ArrayList<>(lister.list(project.directories(), AdaLanguage.EXTENSIONS).stream()
                .filter(file -> project.contains(file.path()))
                .toList());
        if (!sources.paths().isEmpty()) {
            List<String> others = Languages.EXTENSIONS.stream().filter(extension -> !AdaLanguage.EXTENSIONS.contains(extension)).toList();
            files.addAll(lister.list(sources.paths(), others));
        }
        return files;
    }

    private String cacheKey() {
        try {
            String key = FORMAT + "\n" + String.join("\n", sources.paths())
                    + (sources.project() == null ? "" : "\nproject " + sources.project() + "\n" + sources.scenario());
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
        Files.writeString(temp, content);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}

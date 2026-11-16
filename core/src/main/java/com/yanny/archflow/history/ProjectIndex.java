package com.yanny.archflow.history;

import com.yanny.archflow.git.GitRepo;
import com.yanny.archflow.git.SourceFile;
import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.Languages;
import com.yanny.archflow.lang.SourceReader;
import com.yanny.archflow.lang.SourceSet;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class ProjectIndex {
    public record Cover(String project, int files) {
    }

    private final Map<String, Set<String>> files;

    private ProjectIndex(Map<String, Set<String>> files) {
        this.files = files;
    }

    public static ProjectIndex read(GitRepo git, String commit, Map<String, String> scenario, List<String> only) throws IOException {
        SourceReader reader = path -> commit == null ? git.workingFile(path) : git.findFile(commit, path);
        List<SourceFile> projects = commit == null
                ? git.workingCopySources(List.of(), Languages.PROJECT_SUFFIXES)
                : git.commitSources(commit, List.of(), Languages.PROJECT_SUFFIXES);
        Map<Language<?>, List<String>> sources = new HashMap<>();
        Map<String, Set<String>> files = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (SourceFile project : projects) {
            Language<?> language = Languages.ofProject(project.path());
            if (only != null && !only.contains(project.path())
                    || language == null || !language.offersProject(project.path(), project.content().get())) {
                continue;
            }
            List<String> listed = sources.get(language);
            if (listed == null) {
                listed = list(git, commit, language);
                sources.put(language, listed);
            }
            try {
                SourceSet set = language.project(project.path(), scenario, reader);
                files.put(project.path(), new HashSet<>(set.select().apply(under(listed, set.prefixes()))));
            } catch (IOException | RuntimeException e) {
                // A project this scenario cannot evaluate reads no file.
            }
        }
        return new ProjectIndex(files);
    }

    private static List<String> list(GitRepo git, String commit, Language<?> language) throws IOException {
        List<SourceFile> found = commit == null
                ? git.workingCopySources(List.of(), language.suffixes())
                : git.commitSources(commit, List.of(), language.suffixes());
        return found.stream().map(SourceFile::path).toList();
    }

    private static List<String> under(List<String> paths, List<String> prefixes) {
        if (prefixes.isEmpty()) {
            return paths;
        }
        return paths.stream().filter(path -> prefixes.stream().anyMatch(prefix -> path.regionMatches(true, 0, prefix + "/", 0, prefix.length() + 1)))
                .toList();
    }

    public Set<String> files(String project) {
        return files.getOrDefault(project, Set.of());
    }

    public List<String> projectsOf(String file) {
        List<String> found = new ArrayList<>();
        files.forEach((project, read) -> {
            if (read.contains(file)) {
                found.add(project);
            }
        });
        return found;
    }

    public String best(Collection<String> changed) {
        String best = null;
        long most = 0;
        for (Map.Entry<String, Set<String>> entry : files.entrySet()) {
            long count = changed.stream().filter(entry.getValue()::contains).count();
            if (count > most) {
                most = count;
                best = entry.getKey();
            }
        }
        return best;
    }

    public List<Cover> cover(Collection<String> changed) {
        Set<String> left = new LinkedHashSet<>(changed);
        List<Cover> covers = new ArrayList<>();
        while (true) {
            String project = best(left);
            if (project == null) {
                return covers;
            }
            Set<String> read = files.get(project);
            int before = left.size();
            left.removeIf(read::contains);
            covers.add(new Cover(project, before - left.size()));
        }
    }
}

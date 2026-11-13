package com.yanny.archflow.history;

import com.yanny.archflow.diff.Diff;
import com.yanny.archflow.diff.ModelDiff;
import com.yanny.archflow.git.GitRepo;
import com.yanny.archflow.model.Model;
import com.yanny.archflow.view.View;
import com.yanny.archflow.view.ViewOptions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ArchitectureLog {
    private static final Model EMPTY = new Model(List.of(), List.of(), Map.of(), List.of());

    private record Version(String commit, Model full, Model projected) {
        static final Version NONE = new Version(null, EMPTY, EMPTY);
    }

    private final GitRepo git;
    private final ModelSource source;
    private final View view;
    private final ViewOptions options;

    public ArchitectureLog(GitRepo git, ModelSource source, View view, ViewOptions options) {
        this.git = git;
        this.source = source;
        this.view = view;
        this.options = options;
    }

    public List<LogEntry> log(String from, String to) throws IOException {
        List<LogEntry> entries = new ArrayList<>();
        Version previous = Version.NONE;
        for (String commit : git.range(from, to)) {
            String parent = git.parent(commit);
            Version before = parent == null ? Version.NONE : parent.equals(previous.commit()) ? previous : version(parent);
            Version after = version(commit);
            Diff diff = ModelDiff.diff(before.projected(), after.projected(), before.full(), after.full());
            if (!diff.isEmpty()) {
                entries.add(new LogEntry(commit, git.message(commit), diff));
            }
            previous = after;
        }
        return entries;
    }

    private Version version(String commit) throws IOException {
        Model full = source.commit(commit);
        return new Version(commit, full, view.project(full, options));
    }
}

package com.yanny.archflow.plugin;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.yanny.archflow.git.GitRepo;
import com.yanny.archflow.history.ModelSource;
import com.yanny.archflow.history.Sources;
import com.yanny.archflow.model.Model;
import com.yanny.archflow.present.ViewerData;
import com.yanny.archflow.view.ViewOptions;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@Service(Service.Level.PROJECT)
public final class ArchflowService implements Disposable {
    public record Selection(String from, String to, boolean single, Sources sources, int minLines) {
    }

    private final Project project;
    private final Object gitLock = new Object();
    private GitRepo git;
    private ModelSource source;
    private Sources sources;

    public ArchflowService(Project project) {
        this.project = project;
    }

    public static ArchflowService of(Project project) {
        return project.getService(ArchflowService.class);
    }

    public GitRepo git() throws IOException {
        synchronized (gitLock) {
            if (git == null) {
                String base = project.getBasePath();
                if (base == null) {
                    throw new IOException("The project has no directory");
                }
                git = new GitRepo(Path.of(base));
            }
            return git;
        }
    }

    public List<GitRepo.CommitInfo> history(String query, int skip, int limit) throws IOException {
        return git().history("HEAD", query, skip, limit);
    }

    public GitRepo.CommitInfo commit(String revision) throws IOException {
        String id = git().resolve(revision);
        return new GitRepo.CommitInfo(id, git().message(id));
    }

    public String fileAt(String commit, String path) throws IOException {
        return git().fileAt(commit, path);
    }

    public String findFile(String commit, String path) throws IOException {
        return git().findFile(commit, path);
    }

    public synchronized String viewerData(Selection selection) throws IOException {
        ModelSource models = source(selection.sources());
        String afterCommit = selection.to() == null ? null : git().resolve(selection.to());
        Model after = afterCommit == null ? models.workingCopy() : models.commit(afterCommit);
        String beforeCommit = before(selection, afterCommit);
        Model before = beforeCommit == null ? null : models.commit(beforeCommit);
        String title = (beforeCommit == null ? "" : shortId(beforeCommit) + " → ")
                + (afterCommit == null ? "working copy" : shortId(afterCommit));
        ViewOptions options = ViewOptions.DEFAULT.withMinLines(selection.minLines());
        return ViewerData.json(ViewerData.data(title, beforeCommit, before, afterCommit, after, options));
    }

    private String before(Selection selection, String afterCommit) throws IOException {
        if (selection.single()) {
            return afterCommit == null ? git().resolve("HEAD") : git().parent(afterCommit);
        }
        return selection.from() == null ? null : git().resolve(selection.from());
    }

    static String shortId(String commit) {
        return commit.substring(0, 9);
    }

    private ModelSource source(Sources sources) throws IOException {
        if (source == null || !sources.equals(this.sources)) {
            source = new ModelSource(git(), sources, Path.of(PathManager.getSystemPath(), "archflow"));
            this.sources = sources;
        }
        return source;
    }

    @Override
    public void dispose() {
        synchronized (gitLock) {
            if (git != null) {
                git.close();
            }
        }
    }
}

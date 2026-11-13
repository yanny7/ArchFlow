package com.yanny.archflow.plugin;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.yanny.archflow.git.GitRepo;
import com.yanny.archflow.git.SourceFile;
import com.yanny.archflow.history.FactCache;
import com.yanny.archflow.history.ModelSource;
import com.yanny.archflow.history.Progress;
import com.yanny.archflow.history.Sources;
import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.Languages;
import com.yanny.archflow.model.Model;
import com.yanny.archflow.present.ViewerData;
import com.yanny.archflow.present.ViewerSession;
import com.yanny.archflow.view.View;
import com.yanny.archflow.view.ViewOptions;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Service(Service.Level.PROJECT)
public final class ArchflowService implements Disposable {
    public record Selection(String from, String to, boolean single, Sources sources, int minLines) {
    }

    private record Shown(long id, ViewerSession session) {
    }

    private final Project project;
    private final Object gitLock = new Object();
    private GitRepo git;
    private ModelSource source;
    private Sources sources;
    private final AtomicLong sessions = new AtomicLong();
    private volatile Shown shown;
    private final FactCache facts = new FactCache(ArchflowCachesInvalidator.cacheDir().resolve("facts"));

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

    public synchronized String viewerData(Selection selection, Progress progress) throws IOException {
        ModelSource models = source(selection.sources());
        String afterCommit = selection.to() == null ? null : git().resolve(selection.to());
        Progress afterProgress = labelled(progress, afterCommit == null ? "working copy" : shortId(afterCommit));
        Model after = afterCommit == null ? models.workingCopy(afterProgress) : models.commit(afterCommit, afterProgress);
        String beforeCommit = before(selection, afterCommit);
        Model before = beforeCommit == null ? null : models.commit(beforeCommit, labelled(progress, shortId(beforeCommit)));
        progress.report("Preparing the view", 0, 0);
        String title = (beforeCommit == null ? "" : shortId(beforeCommit) + " → ")
                + (afterCommit == null ? "working copy" : shortId(afterCommit));
        ViewOptions options = ViewOptions.DEFAULT.withMinLines(selection.minLines());
        ViewerSession session = new ViewerSession(title, beforeCommit, before, afterCommit, after, options);
        session.graph(View.OUTLINE);
        long id = sessions.incrementAndGet();
        shown = new Shown(id, session);
        return ViewerData.json(session.summary(id));
    }

    public String answer(long session, String request) {
        Shown current = shown;
        return current == null || current.id() != session ? null : current.session().answer(request);
    }

    private static Progress labelled(Progress progress, String label) {
        return (phase, done, total) -> progress.report(label + ": " + phase, done, total);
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
            source = new ModelSource(git(), sources, ArchflowCachesInvalidator.cacheDir(), facts);
            this.sources = sources;
        }
        return source;
    }

    public List<String> projects() throws IOException {
        List<String> projects = new ArrayList<>();
        for (SourceFile file : git().workingCopySources(List.of(), Languages.PROJECT_SUFFIXES)) {
            Language<?> language = Languages.ofProject(file.path());
            if (language != null && language.offersProject(file.path(), file.content().get())) {
                projects.add(file.path());
            }
        }
        projects.sort(String.CASE_INSENSITIVE_ORDER);
        return projects;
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

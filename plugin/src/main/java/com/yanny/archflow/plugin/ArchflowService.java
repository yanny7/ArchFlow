package com.yanny.archflow.plugin;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.yanny.archflow.git.GitRepo;
import com.yanny.archflow.git.SourceFile;
import com.yanny.archflow.history.FactCache;
import com.yanny.archflow.history.ModelSource;
import com.yanny.archflow.history.ProjectIndex;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

@Service(Service.Level.PROJECT)
public final class ArchflowService implements Disposable {
    public record Selection(String from, String to, boolean single, Sources sources, int minLines) {
    }

    public record Built(String data, String project) {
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
    private static final String WORKING_COPY = "working-copy";

    private final Object indexLock = new Object();
    private final Map<String, ProjectIndex> indexes = new LinkedHashMap<>(4, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ProjectIndex> eldest) {
            return size() > 2;
        }
    };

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

    public synchronized Built viewerData(Selection selection, Progress progress) throws IOException {
        String afterCommit = selection.to() == null ? null : git().resolve(selection.to());
        String beforeCommit = before(selection, afterCommit);
        Sources sources = selection.sources();
        ViewerData.Projects projects = null;
        if (sources.project() != null && beforeCommit != null) {
            progress.report("Finding the projects of the changes", 0, 0);
            projects = projects(sources, beforeCommit, afterCommit);
            sources = new Sources(sources.paths(), projects.current(), sources.scenario());
        }
        ModelSource models = source(sources);
        Progress afterProgress = labelled(progress, afterCommit == null ? "working copy" : shortId(afterCommit));
        Model after = afterCommit == null ? models.workingCopy(afterProgress) : models.commit(afterCommit, afterProgress);
        Model before = beforeCommit == null ? null : models.commit(beforeCommit, labelled(progress, shortId(beforeCommit)));
        progress.report("Preparing the view", 0, 0);
        String title = (beforeCommit == null ? "" : shortId(beforeCommit) + " → ")
                + (afterCommit == null ? "working copy" : shortId(afterCommit));
        ViewOptions options = ViewOptions.DEFAULT.withMinLines(selection.minLines());
        ViewerSession session = new ViewerSession(title, beforeCommit, before, afterCommit, after, options);
        session.graph(View.OUTLINE);
        long id = sessions.incrementAndGet();
        shown = new Shown(id, session);
        return new Built(ViewerData.json(session.summary(id, projects, ArchflowSettings.of(project).getState().exclude)), sources.project());
    }

    private ViewerData.Projects projects(Sources sources, String beforeCommit, String afterCommit) throws IOException {
        String project = sources.project();
        Language<?> language = Languages.ofProject(project);
        List<String> changed = language == null ? List.of() : git().changedFiles(beforeCommit, afterCommit, language.suffixes());
        if (changed.isEmpty()) {
            return new ViewerData.Projects(project, null, List.of());
        }
        Set<String> read = ProjectIndex.read(git(), afterCommit, sources.scenario(), List.of(project)).files(project);
        if (read.containsAll(changed)) {
            return new ViewerData.Projects(project, null, List.of());
        }
        ProjectIndex index = index(afterCommit, sources.scenario());
        String best = index.best(changed);
        String current = changed.stream().noneMatch(read::contains) && best != null ? best : project;
        Set<String> shown = current.equals(project) ? read : index.files(current);
        List<ViewerData.ProjectFiles> others = index.cover(changed.stream().filter(file -> !shown.contains(file)).toList()).stream()
                .map(cover -> new ViewerData.ProjectFiles(cover.project(), cover.files())).toList();
        return new ViewerData.Projects(current, current.equals(project) ? null : project, others);
    }

    public List<String> workingProjectsOf(String file, Map<String, String> scenario) throws IOException {
        return index(null, scenario).projectsOf(file);
    }

    public void forgetWorkingProjects() {
        synchronized (indexLock) {
            indexes.keySet().removeIf(key -> key.startsWith(WORKING_COPY));
        }
    }

    private ProjectIndex index(String commit, Map<String, String> scenario) throws IOException {
        String key = (commit == null ? WORKING_COPY : commit) + " " + scenario;
        synchronized (indexLock) {
            ProjectIndex index = indexes.get(key);
            if (index == null) {
                index = ProjectIndex.read(git(), commit, scenario, null);
                indexes.put(key, index);
            }
            return index;
        }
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

package com.yanny.archflow.plugin;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.CaretEvent;
import com.intellij.openapi.editor.event.CaretListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.util.Alarm;
import com.yanny.archflow.history.Sources;
import com.yanny.archflow.lang.Language;
import com.yanny.archflow.lang.Languages;

import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

final class ArchflowPanel extends JPanel implements Disposable {
    private static final int REFRESH_DELAY_MS = 1500;
    private static final int FOLLOW_DELAY_MS = 300;

    private final Project project;
    private final ViewerBridge viewer;
    private final ArchflowToolbar toolbar;
    private final Alarm refresh = new Alarm(Alarm.ThreadToUse.SWING_THREAD, this);
    private final Alarm caret = new Alarm(Alarm.ThreadToUse.SWING_THREAD, this);
    private final AtomicInteger builds = new AtomicInteger();
    private final AtomicInteger reveals = new AtomicInteger();
    private volatile Sources shown;
    private Caret offered;
    private Caret pending;

    private record Caret(VirtualFile file, int line) {
    }

    ArchflowPanel(Project project) {
        super(new BorderLayout());
        this.project = project;
        viewer = new ViewerBridge(project, (chosen, reveal) -> switchProject(chosen, reveal ? offered : null));
        Disposer.register(this, viewer);
        toolbar = new ArchflowToolbar(project, this::rebuild);
        add(toolbar, BorderLayout.NORTH);
        add(viewer.component(), BorderLayout.CENTER);
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            List<String> projects;
            try {
                projects = ArchflowService.of(project).projects();
            } catch (IOException | RuntimeException e) {
                projects = List.of();
            }
            List<String> found = projects;
            ApplicationManager.getApplication().invokeLater(() -> toolbar.projects(found), project.getDisposed());
        });

        project.getMessageBus().connect(this).subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override
            public void after(List<? extends VFileEvent> events) {
                String base = project.getBasePath();
                if (events.stream().anyMatch(event -> Languages.PROJECT_SUFFIXES.stream().anyMatch(event.getPath()::endsWith))) {
                    ApplicationManager.getApplication().executeOnPooledThread(() -> ArchflowService.of(project).forgetWorkingProjects());
                }
                boolean sources = events.stream()
                        .anyMatch(event -> Languages.WATCHED.stream().anyMatch(event.getPath()::endsWith) && base != null && event.getPath().startsWith(base));
                if (toolbar.workingCopy() && sources) {
                    refresh.cancelAllRequests();
                    refresh.addRequest(ArchflowPanel.this::rebuild, REFRESH_DELAY_MS);
                }
            }
        });
        EditorFactory.getInstance().getEventMulticaster().addCaretListener(new CaretListener() {
            @Override
            public void caretPositionChanged(CaretEvent event) {
                Editor editor = event.getEditor();
                if (toolbar.following() && project.equals(editor.getProject()) && isShowing()) {
                    VirtualFile file = FileDocumentManager.getInstance().getFile(editor.getDocument());
                    int line = event.getNewPosition().line + 1;
                    caret.cancelAllRequests();
                    caret.addRequest(() -> reveal(file, line, true), FOLLOW_DELAY_MS);
                }
            }
        }, this);
        rebuild();
    }

    void showCommits(String fromRevision, String toRevision) {
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                ArchflowService service = ArchflowService.of(project);
                CommitPicker.Choice toChoice = CommitPicker.Choice.of(service.commit(toRevision));
                CommitPicker.Choice fromChoice = fromRevision == null ? null : CommitPicker.Choice.of(service.commit(fromRevision));
                ApplicationManager.getApplication().invokeLater(() -> {
                    toolbar.showCommits(fromChoice, toChoice);
                    rebuild();
                }, project.getDisposed());
            } catch (IOException e) {
                viewer.message("Archflow cannot read git: " + e.getMessage());
            }
        });
    }

    private void rebuild() {
        ArchflowService.Selection selection = toolbar.selection();
        viewer.message("Building the model…");
        int build = builds.incrementAndGet();
        new Task.Backgroundable(project, "Building the architecture model", true) {
            @Override
            public void run(ProgressIndicator indicator) {
                try {
                    ArchflowService.Built built = ArchflowService.of(project).viewerData(selection, (phase, done, total) -> {
                        if (build != builds.get()) {
                            throw new ProcessCanceledException();
                        }
                        indicator.checkCanceled();
                        indicator.setText(phase);
                        indicator.setIndeterminate(total <= 0);
                        if (total > 0) {
                            indicator.setFraction((double) done / total);
                        }
                        indicator.setText2(total > 0 ? done + " / " + total + " files" : "");
                    });
                    if (build == builds.get()) {
                        Sources sources = selection.sources();
                        shown = new Sources(sources.paths(), built.project(), sources.scenario());
                        viewer.load(built.data());
                        ApplicationManager.getApplication().invokeLater(() -> afterBuild(build, sources.project(), built.project()),
                                project.getDisposed());
                    }
                } catch (ProcessCanceledException e) {
                    if (build == builds.get()) {
                        viewer.message("Building the model was cancelled.");
                    }
                    throw e;
                } catch (Exception e) {
                    viewer.message("Archflow failed: " + e.getMessage());
                }
            }
        }.queue();
    }

    private void afterBuild(int build, String requested, String built) {
        if (build != builds.get()) {
            return;
        }
        if (!Objects.equals(requested, built)) {
            toolbar.project(built);
        }
        Caret caret = pending;
        pending = null;
        if (caret != null) {
            reveal(caret.file(), caret.line(), false);
        }
    }

    private void switchProject(String chosen, Caret reveal) {
        pending = reveal;
        toolbar.project(chosen);
        rebuild();
    }

    void reveal(VirtualFile file, int line, boolean following) {
        if (file == null || !file.isInLocalFileSystem()) {
            return;
        }
        String commit = toolbar.toRevision();
        Sources sources = shown;
        int reveal = reveals.incrementAndGet();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                ArchflowService service = ArchflowService.of(project);
                Path root = service.git().workTree();
                Path path = file.toNioPath();
                if (!path.startsWith(root)) {
                    return;
                }
                String relative = root.relativize(path).toString().replace('\\', '/');
                List<String> projects = projectsElsewhere(service, sources, relative);
                if (reveal != reveals.get()) {
                    return;
                }
                if (projects.isEmpty()) {
                    viewer.reveal(relative, line, commit == null || sameAs(file, commit, relative), following);
                } else {
                    ApplicationManager.getApplication().invokeLater(
                            () -> elsewhere(new Caret(file, line), sources.project(), projects, following), project.getDisposed());
                }
            } catch (IOException e) {
                viewer.message("Archflow cannot read git: " + e.getMessage());
            }
        });
    }

    private static List<String> projectsElsewhere(ArchflowService service, Sources sources, String file) throws IOException {
        if (sources == null || sources.project() == null) {
            return List.of();
        }
        Language<?> language = Languages.ofProject(sources.project());
        if (language == null || language.suffixes().stream().noneMatch(file::endsWith)) {
            return List.of();
        }
        List<String> projects = service.workingProjectsOf(file, sources.scenario());
        return projects.contains(sources.project()) ? List.of() : projects;
    }

    private void elsewhere(Caret caret, String current, List<String> projects, boolean following) {
        if (following) {
            offered = caret;
            viewer.elsewhere(caret.file().getName(), current, projects);
        } else if (projects.size() == 1) {
            switchProject(projects.getFirst(), caret);
        } else {
            JBPopupFactory.getInstance().createPopupChooserBuilder(projects)
                    .setTitle(caret.file().getName() + " is not in " + current + ", show it in")
                    .setItemChosenCallback(chosen -> switchProject(chosen, caret))
                    .createPopup()
                    .showCenteredInCurrentWindow(project);
        }
    }

    private boolean sameAs(VirtualFile file, String commit, String path) {
        String text = ApplicationManager.getApplication().runReadAction((Computable<String>) () -> {
            Document document = FileDocumentManager.getInstance().getDocument(file);
            return document == null ? null : document.getText();
        });
        try {
            return text != null && text.equals(StringUtil.convertLineSeparators(ArchflowService.of(project).fileAt(commit, path)));
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public void dispose() {
    }
}

package com.yanny.archflow.plugin;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.diff.util.DiffUserDataKeys;
import com.intellij.diff.util.Side;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.testFramework.LightVirtualFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

final class SourceNavigator {
    private static final Logger LOG = Logger.getInstance(SourceNavigator.class);

    private SourceNavigator() {
    }

    static void open(Project project, String file, int line, String commit) {
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            VirtualFile target;
            try {
                target = commit == null ? workingFile(project, file) : fileAt(project, file, commit);
            } catch (IOException e) {
                LOG.warn("Cannot open " + file + (commit == null ? "" : " at " + commit), e);
                return;
            }
            if (target != null) {
                ApplicationManager.getApplication().invokeLater(
                        () -> new OpenFileDescriptor(project, target, Math.max(line - 1, 0), 0).navigate(true), project.getDisposed());
            }
        });
    }

    static void diff(Project project, String file, int line, String before, String after, boolean lineBefore) {
        record Sides(String before, String after, VirtualFile workingFile) {
        }
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            Sides sides;
            try {
                ArchflowService service = ArchflowService.of(project);
                sides = after == null
                        ? new Sides(service.findFile(before, file), null, workingFile(project, file))
                        : new Sides(service.findFile(before, file), service.findFile(after, file), null);
            } catch (IOException e) {
                LOG.warn("Cannot compare " + file + " between " + before + " and " + (after == null ? "the working copy" : after), e);
                return;
            }
            String name = Path.of(file).getFileName().toString();
            String afterTitle = after == null ? "Working copy" : ArchflowService.shortId(after);
            ApplicationManager.getApplication().invokeLater(() -> {
                String afterText = sides.workingFile() != null ? documentText(sides.workingFile()) : sides.after();
                if (sides.before() != null && afterText != null
                        && StringUtil.convertLineSeparators(sides.before()).equals(StringUtil.convertLineSeparators(afterText))) {
                    VirtualFile target = sides.workingFile() != null ? sides.workingFile() : light(name, after, sides.after());
                    new OpenFileDescriptor(project, target, Math.max(line - 1, 0), 0).navigate(true);
                    StatusBar.Info.set(name + " is the same in " + ArchflowService.shortId(before) + " and "
                            + afterTitle.toLowerCase(Locale.ROOT) + ", the change is in the code this place reaches", project);
                    return;
                }
                DiffContentFactory factory = DiffContentFactory.getInstance();
                FileType type = FileTypeManager.getInstance().getFileTypeByFileName(name);
                DiffContent left = content(project, factory, type, sides.before());
                DiffContent right = sides.workingFile() != null
                        ? factory.create(project, sides.workingFile())
                        : content(project, factory, type, sides.after());
                SimpleDiffRequest request = new SimpleDiffRequest(name + ": " + ArchflowService.shortId(before) + " → " + afterTitle,
                        left, right, ArchflowService.shortId(before), afterTitle);
                request.putUserData(DiffUserDataKeys.SCROLL_TO_LINE, Pair.create(lineBefore ? Side.LEFT : Side.RIGHT, Math.max(line - 1, 0)));
                DiffManager.getInstance().showDiff(project, request);
            }, project.getDisposed());
        });
    }

    private static DiffContent content(Project project, DiffContentFactory factory, FileType type, String text) {
        return text == null ? factory.createEmpty() : factory.create(project, text, type);
    }

    private static VirtualFile workingFile(Project project, String file) throws IOException {
        Path path = ArchflowService.of(project).git().workTree().resolve(file);
        return LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
    }

    private static String documentText(VirtualFile file) {
        Document document = FileDocumentManager.getInstance().getDocument(file);
        return document == null ? null : document.getText();
    }

    private static VirtualFile fileAt(Project project, String file, String commit) throws IOException {
        return light(Path.of(file).getFileName().toString(), commit, ArchflowService.of(project).fileAt(commit, file));
    }

    private static VirtualFile light(String name, String commit, String text) {
        int dot = name.lastIndexOf('.');
        String title = dot > 0
                ? name.substring(0, dot) + " @ " + ArchflowService.shortId(commit) + name.substring(dot)
                : name + " @ " + ArchflowService.shortId(commit);
        LightVirtualFile light = new LightVirtualFile(title, FileTypeManager.getInstance().getFileTypeByFileName(name), text);
        light.setWritable(false);
        return light;
    }
}

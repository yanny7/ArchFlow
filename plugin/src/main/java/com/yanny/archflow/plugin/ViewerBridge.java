package com.yanny.archflow.plugin;

import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.JBColor;
import com.intellij.ui.jcef.JBCefBrowser;
import com.intellij.ui.jcef.JBCefBrowserBase;
import com.intellij.ui.jcef.JBCefJSQuery;
import com.yanny.archflow.present.ViewerData;
import com.yanny.archflow.viewer.ViewerPage;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefLoadHandlerAdapter;

import javax.swing.JComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

final class ViewerBridge implements Disposable {
    private final Project project;
    private final JBCefBrowser browser = new JBCefBrowser();
    private final JBCefJSQuery openQuery;
    private final JBCefJSQuery diffQuery;
    private final JBCefJSQuery query;
    private final JBCefJSQuery projectQuery;
    private final JBCefJSQuery excludeQuery;
    private final List<String> pending = new ArrayList<>();
    private boolean loaded;

    ViewerBridge(Project project, BiConsumer<String, Boolean> projectChosen) {
        this.project = project;
        Disposer.register(this, browser);
        openQuery = JBCefJSQuery.create((JBCefBrowserBase) browser);
        Disposer.register(this, openQuery);
        openQuery.addHandler(request -> {
            String[] parts = request.split("\n", -1);
            SourceNavigator.open(project, parts[0], Integer.parseInt(parts[1]), parts[2].isEmpty() ? null : parts[2]);
            return null;
        });
        diffQuery = JBCefJSQuery.create((JBCefBrowserBase) browser);
        Disposer.register(this, diffQuery);
        diffQuery.addHandler(request -> {
            String[] parts = request.split("\n", -1);
            SourceNavigator.diff(project, parts[0], Integer.parseInt(parts[1]), parts[2], parts[3].isEmpty() ? null : parts[3],
                    Boolean.parseBoolean(parts[4]));
            return null;
        });
        query = JBCefJSQuery.create((JBCefBrowserBase) browser);
        Disposer.register(this, query);
        query.addHandler(request -> {
            ApplicationManager.getApplication().executeOnPooledThread(() -> answer(request));
            return null;
        });
        projectQuery = JBCefJSQuery.create((JBCefBrowserBase) browser);
        Disposer.register(this, projectQuery);
        projectQuery.addHandler(request -> {
            String[] parts = request.split("\n", -1);
            ApplicationManager.getApplication().invokeLater(() -> projectChosen.accept(parts[0], Boolean.parseBoolean(parts[1])),
                    project.getDisposed());
            return null;
        });
        excludeQuery = JBCefJSQuery.create((JBCefBrowserBase) browser);
        Disposer.register(this, excludeQuery);
        excludeQuery.addHandler(request -> {
            List<String> exclude = request.isEmpty() ? List.of() : List.of(request.split("\n"));
            ApplicationManager.getApplication().invokeLater(() -> ArchflowSettings.of(project).getState().exclude = new ArrayList<>(exclude),
                    project.getDisposed());
            return null;
        });
        browser.getJBCefClient().addLoadHandler(new CefLoadHandlerAdapter() {
            @Override
            public void onLoadEnd(CefBrowser cefBrowser, CefFrame frame, int httpStatusCode) {
                if (frame.isMain()) {
                    ApplicationManager.getApplication().invokeLater(ViewerBridge.this::pageLoaded);
                }
            }
        }, browser.getCefBrowser());
        ApplicationManager.getApplication().getMessageBus().connect(this)
                .subscribe(LafManagerListener.TOPIC, (LafManagerListener) source -> applyTheme());
        browser.loadHTML(ViewerPage.html(null));
    }

    JComponent component() {
        return browser.getComponent();
    }

    void load(String dataJson) {
        deliver("archflowLoad(" + ViewerPage.parse(dataJson) + ");");
    }

    void message(String text) {
        deliver("archflowMessage(" + jsString(text) + ");");
    }

    void reveal(String file, int line, boolean exact, boolean following) {
        deliver("if (window.archflowReveal) archflowReveal(" + jsString(file) + ", " + line + ", " + exact + ", " + following + ");");
    }

    void elsewhere(String file, String current, List<String> projects) {
        deliver("if (window.archflowElsewhere) archflowElsewhere(" + jsString(file) + ", " + jsString(current) + ", "
                + ViewerPage.parse(ViewerData.json(projects)) + ");");
    }

    private void pageLoaded() {
        execute("window.archflowOpen = function (file, line, commit) {"
                + openQuery.inject("file + '\\n' + line + '\\n' + (commit || '')") + "};");
        execute("window.archflowDiff = function (file, line, before, after, removed) {"
                + diffQuery.inject("file + '\\n' + line + '\\n' + before + '\\n' + (after || '') + '\\n' + removed") + "};");
        execute("window.archflowQuery = function (id, session, request) {"
                + query.inject("id + '\\n' + session + '\\n' + request") + "};");
        execute("window.archflowProject = function (project, reveal) {"
                + projectQuery.inject("project + '\\n' + Boolean(reveal)") + "};");
        execute("window.archflowExclude = function (exclude) {" + excludeQuery.inject("exclude.join('\\n')") + "};");
        applyTheme();
        loaded = true;
        pending.forEach(this::execute);
        pending.clear();
    }

    private void answer(String request) {
        String[] parts = request.split("\n", 3);
        try {
            String answer = ArchflowService.of(project).answer(Long.parseLong(parts[1]), parts[2]);
            if (answer != null) {
                deliver("archflowAnswer(" + parts[0] + ", " + ViewerPage.parse(answer) + ");");
            }
        } catch (RuntimeException e) {
            message("Archflow failed: " + e.getMessage());
        }
    }

    private void applyTheme() {
        execute("if (window.archflowTheme) archflowTheme('" + (JBColor.isBright() ? "light" : "dark") + "');");
    }

    private void deliver(String script) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (loaded) {
                execute(script);
            } else {
                pending.add(script);
            }
        }, project.getDisposed());
    }

    private void execute(String script) {
        browser.getCefBrowser().executeJavaScript(script, browser.getCefBrowser().getURL(), 0);
    }

    private static String jsString(String text) {
        return "'" + text.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ") + "'";
    }

    @Override
    public void dispose() {
    }
}

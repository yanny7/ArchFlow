package com.yanny.archflow.plugin;

import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.components.DropDownLink;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class ProjectPicker extends DropDownLink<String> {
    private static final String NONE = "none";

    private List<String> projects = List.of();

    ProjectPicker(String selected, Consumer<String> chosen) {
        super(selected.isEmpty() ? NONE : selected, link -> ((ProjectPicker) link).popup(chosen));
        setToolTipText("The project file (a GNAT .gpr) whose sources are read; other languages are then read only under Paths");
    }

    void projects(List<String> projects) {
        this.projects = List.copyOf(projects);
    }

    void select(String project) {
        String item = project == null || project.isEmpty() ? NONE : project;
        setSelectedItem(item);
        setText(item);
    }

    String project() {
        String selected = getSelectedItem();
        return selected == null || selected.equals(NONE) ? "" : selected;
    }

    private JBPopup popup(Consumer<String> chosen) {
        List<String> items = new ArrayList<>();
        items.add(NONE);
        items.addAll(projects);
        return JBPopupFactory.getInstance().createPopupChooserBuilder(items)
                .setNamerForFiltering(item -> item)
                .setVisibleRowCount(20)
                .setItemChosenCallback(item -> {
                    setSelectedItem(item);
                    setText(item);
                    chosen.accept(item);
                })
                .createPopup();
    }
}

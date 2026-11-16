package com.yanny.archflow.plugin;

import com.intellij.openapi.project.Project;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.WrapLayout;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import java.awt.FlowLayout;
import java.util.Arrays;
import java.util.List;

final class ArchflowToolbar extends JPanel {
    private static final CommitPicker.Choice NONE = new CommitPicker.Choice(null, "None", "None");
    private static final CommitPicker.Choice WORKING_COPY = new CommitPicker.Choice(null, "Working copy", "Working copy");

    private final Project project;
    private final CommitPicker from;
    private final CommitPicker to;
    private final JBLabel fromLabel = new JBLabel("From");
    private final JBCheckBox single = new JBCheckBox("Single commit");
    private final JBTextField paths = new JBTextField(30);
    private final JBLabel projectLabel = new JBLabel("Project");
    private final ProjectPicker projectPicker;
    private final JBLabel scenarioLabel = new JBLabel("Scenario");
    private final JBTextField scenario = new JBTextField(16);
    private final JSpinner minLines = new JSpinner(new SpinnerNumberModel(10, 1, 1000, 1));
    private final JBCheckBox follow = new JBCheckBox("Follow caret");

    ArchflowToolbar(Project project, Runnable rebuild) {
        super(new WrapLayout(FlowLayout.LEFT));
        this.project = project;
        ArchflowSettings.Data settings = settings();
        paths.setText(String.join(", ", settings.paths));
        projectPicker = new ProjectPicker(settings.project, item -> rebuild.run());
        scenario.setText(settings.scenario);
        scenario.setToolTipText("Scenario variables of the project, like TARGET=x86_64-windows BUILD=debug");
        minLines.setValue(settings.minLines);
        follow.setSelected(settings.followCaret);
        follow.addActionListener(event -> settings().followCaret = follow.isSelected());
        from = new CommitPicker(project, NONE, choice -> rebuild.run());
        to = new CommitPicker(project, WORKING_COPY, choice -> rebuild.run());
        single.setToolTipText("Shows the changes of the To commit, or of the working copy against HEAD");
        single.setSelected(settings.singleCommit);
        single.addActionListener(event -> {
            settings().singleCommit = single.isSelected();
            showFrom();
            rebuild.run();
        });
        showFrom();
        JButton show = new JButton("Show");
        show.addActionListener(event -> rebuild.run());
        paths.addActionListener(event -> rebuild.run());
        scenario.addActionListener(event -> rebuild.run());
        minLines.addChangeListener(event -> rebuild.run());
        add(single);
        add(fromLabel);
        add(from);
        add(new JBLabel("To"));
        add(to);
        add(new JBLabel("Paths"));
        add(paths);
        add(projectLabel);
        add(projectPicker);
        add(scenarioLabel);
        add(scenario);
        add(new JBLabel("Min lines"));
        add(minLines);
        add(show);
        add(follow);
        showProject(!settings.project.isEmpty());
    }

    private ArchflowSettings.Data settings() {
        return ArchflowSettings.of(project).getState();
    }

    ArchflowService.Selection selection() {
        ArchflowSettings.Data settings = settings();
        settings.paths = Arrays.stream(paths.getText().split(",")).map(String::trim).filter(path -> !path.isEmpty()).toList();
        settings.project = projectPicker.project();
        settings.scenario = scenario.getText().trim();
        settings.minLines = (Integer) minLines.getValue();
        return new ArchflowService.Selection(from.getSelectedItem().revision(), to.getSelectedItem().revision(), single.isSelected(),
                settings.sources(), settings.minLines);
    }

    void projects(List<String> projects) {
        projectPicker.projects(projects);
        showProject(!projects.isEmpty() || !projectPicker.project().isEmpty());
    }

    void showCommits(CommitPicker.Choice fromChoice, CommitPicker.Choice toChoice) {
        to.select(toChoice);
        single.setSelected(fromChoice == null);
        settings().singleCommit = fromChoice == null;
        if (fromChoice != null) {
            from.select(fromChoice);
        }
        showFrom();
    }

    void project(String project) {
        projectPicker.select(project);
        settings().project = project == null ? "" : project;
    }

    boolean workingCopy() {
        return to.getSelectedItem() == WORKING_COPY;
    }

    String toRevision() {
        return to.getSelectedItem().revision();
    }

    boolean following() {
        return follow.isSelected();
    }

    private void showProject(boolean visible) {
        projectLabel.setVisible(visible);
        projectPicker.setVisible(visible);
        scenarioLabel.setVisible(visible);
        scenario.setVisible(visible);
    }

    private void showFrom() {
        fromLabel.setVisible(!single.isSelected());
        from.setVisible(!single.isSelected());
    }
}

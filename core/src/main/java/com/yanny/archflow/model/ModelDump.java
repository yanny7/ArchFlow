package com.yanny.archflow.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class ModelDump {
    private final Model model;
    private final List<String> lines = new ArrayList<>();

    private ModelDump(Model model) {
        this.model = model;
    }

    public static List<String> dump(Model model) {
        ModelDump dump = new ModelDump(model);
        dump.children(null, "");
        model.edges().forEach(e -> dump.lines.add(e.kind().name().toLowerCase() + " " + e.from() + " -> " + e.to()));
        return dump.lines;
    }

    private void children(Node parent, String indent) {
        String parentId = parent == null ? null : parent.id();
        for (Node node : model.nodes()) {
            if (Objects.equals(node.parent(), parentId)) {
                lines.add(indent + node.kind().name().toLowerCase() + " " + relativeId(node, parentId) + place(node, parent));
                steps(model.flow(node.id()), indent + "  ");
                children(node, indent + "  ");
            }
        }
    }

    private static String relativeId(Node node, String parentId) {
        boolean nested = parentId != null && node.id().length() > parentId.length() && node.id().startsWith(parentId);
        return nested ? node.id().substring(parentId.length() + 1) : node.id();
    }

    private static String place(Node node, Node parent) {
        Location location = node.location();
        if (location == null) {
            return "";
        }
        boolean sameFile = parent != null && parent.location() != null && parent.location().file().equals(location.file());
        return " " + (sameFile ? "" : location.file() + ":") + location.line() + "-" + location.endLine();
    }

    private void steps(List<Step> steps, String indent) {
        for (FlowText.Line line : FlowText.lines(steps)) {
            String number = line.line() == FlowText.Line.NONE ? "" : line.line() + " ";
            lines.add(indent + "  ".repeat(line.depth()) + number + line.text());
        }
    }
}

package com.yanny.archflow.present;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.yanny.archflow.model.FlowChart;
import com.yanny.archflow.model.FlowText;

import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ViewerData {
    public record Data(String title, String commit, String beforeCommit, List<String> views, Long session,
                       Map<String, Graph> graphs, Map<String, Map<String, Details>> details, Map<String, Map<String, List<GraphSite>>> sites,
                       Projects projects, List<String> exclude) {
    }

    public record Projects(String current, String previous, List<ProjectFiles> others) {
    }

    public record ProjectFiles(String project, int files) {
    }

    public record Graph(String view, List<GraphNode> nodes, List<GraphEdge> edges, List<ChangeEntry> changes) {
    }

    public record GraphNode(String id, String kind, String name, String parent, String file, int line, int lines,
                            String change, String previousId, boolean chart, boolean test) {
    }

    public record GraphEdge(String kind, String from, String to, String change) {
    }

    public record GraphSite(String kind, String file, int line, String text) {
    }

    public record ChangeEntry(String target, String to, String change, String text) {
    }

    public record Details(List<FlowText.Line> flow, FlowChart chart) {
    }

    public record Located(List<GraphEdge> edges, List<String> nodes, List<String> files, String elsewhere) {
    }

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private ViewerData() {
    }

    public static String json(Object data) {
        return GSON.toJson(data);
    }

    static String name(Enum<?> value) {
        return value == null ? null : value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    static String key(GraphEdge edge) {
        return edge.kind() + "|" + edge.from() + "|" + edge.to();
    }
}

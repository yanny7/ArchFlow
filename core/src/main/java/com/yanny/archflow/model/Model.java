package com.yanny.archflow.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public record Model(List<Node> nodes, List<Edge> edges, Map<String, List<Step>> flows, List<Site> sites) {
    public Model {
        nodes = nodes.stream().sorted(Comparator.comparing(Node::id)).toList();
        edges = edges.stream().distinct().sorted().toList();
        TreeMap<String, List<Step>> sorted = new TreeMap<>();
        flows.forEach((method, steps) -> sorted.put(method, List.copyOf(steps)));
        flows = Collections.unmodifiableSortedMap(sorted);
        sites = sites.stream().distinct().sorted().toList();
    }

    public List<Step> flow(String method) {
        return flows.getOrDefault(method, List.of());
    }

    public static Model merge(List<Model> models) {
        if (models.size() == 1) {
            return models.getFirst();
        }
        Map<String, Node> nodes = new LinkedHashMap<>();
        List<Edge> edges = new ArrayList<>();
        Map<String, List<Step>> flows = new HashMap<>();
        List<Site> sites = new ArrayList<>();
        for (Model model : models) {
            for (Node node : model.nodes()) {
                Node other = nodes.putIfAbsent(node.id(), node);
                if (other != null && !(other.kind() == NodeKind.PACKAGE && node.kind() == NodeKind.PACKAGE)) {
                    throw new IllegalStateException("Two languages declare " + node.id() + ": " + place(other) + " and " + place(node));
                }
            }
            edges.addAll(model.edges());
            flows.putAll(model.flows());
            sites.addAll(model.sites());
        }
        return new Model(List.copyOf(nodes.values()), edges, flows, sites);
    }

    private static String place(Node node) {
        return node.location() == null ? node.kind().name().toLowerCase() : node.location().file() + ":" + node.location().line();
    }
}

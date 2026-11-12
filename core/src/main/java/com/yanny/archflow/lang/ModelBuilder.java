package com.yanny.archflow.lang;

import com.yanny.archflow.model.Edge;
import com.yanny.archflow.model.Model;
import com.yanny.archflow.model.Node;
import com.yanny.archflow.model.Site;
import com.yanny.archflow.model.Step;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ModelBuilder {
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final Map<String, List<Step>> flows = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private final List<Site> sites = new ArrayList<>();

    public boolean node(Node node) {
        return nodes.putIfAbsent(node.id(), node) == null;
    }

    public void flow(String method, List<Step> steps) {
        flows.put(method, steps);
    }

    public void edge(Edge edge) {
        edges.add(edge);
    }

    public void site(Site site) {
        sites.add(site);
    }

    public Set<Edge> edges() {
        return Set.copyOf(edges);
    }

    public Model build() {
        return new Model(List.copyOf(nodes.values()), edges, flows, sites);
    }
}

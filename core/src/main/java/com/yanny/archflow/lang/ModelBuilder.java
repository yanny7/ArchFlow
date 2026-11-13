package com.yanny.archflow.lang;

import com.yanny.archflow.model.Edge;
import com.yanny.archflow.model.EdgeKind;
import com.yanny.archflow.model.Model;
import com.yanny.archflow.model.Node;
import com.yanny.archflow.model.NodeKind;
import com.yanny.archflow.model.Site;
import com.yanny.archflow.model.SiteKind;
import com.yanny.archflow.model.Step;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

public final class ModelBuilder {
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final Map<String, List<Step>> flows = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private final List<Site> sites = new ArrayList<>();

    public boolean node(Node node) {
        return nodes.putIfAbsent(node.id(), node) == null;
    }

    public void directories(Collection<String> files, Set<String> taken) {
        Set<String> directories = new TreeSet<>();
        for (String file : files) {
            for (String directory = directory(file, taken); directory != null; directory = directory(directory, taken)) {
                directories.add(directory);
            }
        }
        for (String directory : directories) {
            node(new Node(directory, NodeKind.PACKAGE, directory, directory(directory, taken), null));
        }
    }

    public static String directory(String path, Set<String> taken) {
        for (int slash = path.lastIndexOf('/'); slash > 0; slash = path.lastIndexOf('/', slash - 1)) {
            String directory = path.substring(0, slash);
            if (!taken.contains(directory)) {
                return directory;
            }
        }
        return null;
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

    public void depend(String from, String to, SiteKind kind, String file, int line, String text) {
        if (to == null || to.equals(from) || inside(from, to) || inside(to, from)) {
            return;
        }
        Edge edge = new Edge(EdgeKind.DEPENDENCY, from, to);
        edge(edge);
        site(new Site(edge, kind, file, line, text));
    }

    public void call(String method, String container, String target, String file, int line, String text) {
        edge(new Edge(EdgeKind.CALL, method, target));
        int hash = target.indexOf('#');
        depend(container, hash < 0 ? target : target.substring(0, hash), SiteKind.CALL, file, line, text);
    }

    private static boolean inside(String id, String container) {
        return id.length() > container.length() && id.startsWith(container) && ".#/".indexOf(id.charAt(container.length())) >= 0;
    }

    public static <C> List<Step> steps(List<FlowFact<C>> facts, Function<FlowFact.Call<C>, Step.Call> calls) {
        return facts.stream().map(fact -> step(fact, calls)).filter(Objects::nonNull).toList();
    }

    private static <C> Step step(FlowFact<C> fact, Function<FlowFact.Call<C>, Step.Call> calls) {
        return switch (fact) {
            case FlowFact.Call<C> call -> calls.apply(call);
            case FlowFact.Branch<C> branch -> new Step.Branch(branch.line(), branch.subject(), branch.arms().stream()
                    .map(arm -> new Step.Arm(arm.condition(), steps(arm.facts(), calls)))
                    .toList());
            case FlowFact.Loop<C> loop -> new Step.Loop(loop.line(), loop.header(), steps(loop.facts(), calls));
            case FlowFact.Return<C> ret -> new Step.Return(ret.line());
            case FlowFact.Throw<C> thrown -> new Step.Throw(thrown.line(), thrown.text());
        };
    }

    public Set<Edge> edges() {
        return Set.copyOf(edges);
    }

    public Model build() {
        return new Model(List.copyOf(nodes.values()), edges, flows, sites);
    }
}

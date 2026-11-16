package com.yanny.archflow.present;

import com.google.gson.Gson;
import com.yanny.archflow.diff.Change;
import com.yanny.archflow.diff.Diff;
import com.yanny.archflow.diff.DiffText;
import com.yanny.archflow.diff.EdgeChange;
import com.yanny.archflow.diff.ModelDiff;
import com.yanny.archflow.diff.NodeChange;
import com.yanny.archflow.lang.Languages;
import com.yanny.archflow.model.Edge;
import com.yanny.archflow.model.EdgeKind;
import com.yanny.archflow.model.FlowChart;
import com.yanny.archflow.model.FlowText;
import com.yanny.archflow.model.Model;
import com.yanny.archflow.model.Node;
import com.yanny.archflow.model.NodeKind;
import com.yanny.archflow.model.Site;
import com.yanny.archflow.model.SiteKind;
import com.yanny.archflow.model.Step;
import com.yanny.archflow.present.ViewerData.ChangeEntry;
import com.yanny.archflow.present.ViewerData.Data;
import com.yanny.archflow.present.ViewerData.Details;
import com.yanny.archflow.present.ViewerData.Graph;
import com.yanny.archflow.present.ViewerData.GraphEdge;
import com.yanny.archflow.present.ViewerData.GraphNode;
import com.yanny.archflow.present.ViewerData.GraphSite;
import com.yanny.archflow.present.ViewerData.Located;
import com.yanny.archflow.view.View;
import com.yanny.archflow.view.ViewOptions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static com.yanny.archflow.present.ViewerData.name;

public final class ViewerSession {
    private static final Set<SiteKind> DECLARING = EnumSet.of(SiteKind.PARAMETER, SiteKind.RETURN, SiteKind.SUPERTYPE, SiteKind.DECLARATION);
    private static final Gson GSON = new Gson();

    private record Request(String type, String view, String id, List<GraphEdge> edges, String file, int line, boolean exact) {
    }

    private final String title;
    private final String beforeCommit;
    private final Model before;
    private final String commit;
    private final Model after;
    private final ViewOptions options;
    private final Map<View, Projection> projections = new EnumMap<>(View.class);

    public ViewerSession(String title, String beforeCommit, Model before, String commit, Model after, ViewOptions options) {
        this.title = title;
        this.beforeCommit = beforeCommit;
        this.before = before;
        this.commit = commit;
        this.after = after;
        this.options = options;
    }

    public Data summary(long session, ViewerData.Projects projects, List<String> exclude) {
        return new Data(title, commit, beforeCommit, views(), session, null, null, null, projects, List.copyOf(exclude));
    }

    public synchronized Data embedded(List<String> exclude) {
        Map<String, Graph> graphs = new LinkedHashMap<>();
        Map<String, Map<String, Details>> details = new LinkedHashMap<>();
        Map<String, Map<String, List<GraphSite>>> sites = new LinkedHashMap<>();
        for (View view : View.values()) {
            Projection projection = projection(view);
            Map<String, Details> viewDetails = new LinkedHashMap<>();
            projection.graph().nodes().stream().filter(GraphNode::chart).forEach(node -> viewDetails.put(node.id(), projection.details(node.id())));
            Map<String, List<GraphSite>> viewSites = new LinkedHashMap<>();
            for (GraphEdge edge : projection.graph().edges()) {
                List<GraphSite> found = projection.sites(edge);
                if (!found.isEmpty()) {
                    viewSites.put(ViewerData.key(edge), found);
                }
            }
            graphs.put(name(view), projection.graph());
            details.put(name(view), viewDetails);
            sites.put(name(view), viewSites);
        }
        return new Data(title, commit, beforeCommit, views(), null, graphs, details, sites, null, List.copyOf(exclude));
    }

    public synchronized String answer(String requestJson) {
        Request request = GSON.fromJson(requestJson, Request.class);
        View view = view(request.view());
        Object answer = switch (request.type()) {
            case "graph" -> projection(view).graph();
            case "details" -> projection(view).details(request.id());
            case "sites" -> request.edges().stream().map(projection(view)::sites).toList();
            case "locate" -> locate(view, request.file(), request.line(), request.exact());
            default -> throw new IllegalArgumentException("Unknown request " + request.type());
        };
        return ViewerData.json(answer);
    }

    public synchronized Graph graph(View view) {
        return projection(view).graph();
    }

    private static List<String> views() {
        return Arrays.stream(View.values()).map(ViewerData::name).toList();
    }

    private static View view(String name) {
        return View.valueOf(name.toUpperCase(Locale.ROOT).replace('-', '_'));
    }

    private Projection projection(View view) {
        return projections.computeIfAbsent(view, key -> new Projection(name(key),
                before == null ? null : key.project(before, options), key.project(after, options), before, after));
    }

    private Located locate(View view, String file, int line, boolean exact) {
        Projection projection = projection(view);
        List<String> files = projection.inFile(file).stream()
                .filter(node -> node.kind() == NodeKind.TYPE || node.kind() == NodeKind.MODULE)
                .map(Node::id)
                .toList();
        if (!exact) {
            return new Located(List.of(), List.of(), files, null);
        }
        List<String> nodes = projection.containing(file, line).stream().map(Node::id).toList();
        List<Node> everywhere = view == View.ALL_FUNCTIONS ? List.of() : projection(View.ALL_FUNCTIONS).containing(file, line);
        String elsewhere = everywhere.isEmpty() ? null : everywhere.getFirst().id();
        return new Located(projection.used(file, line), nodes, files, elsewhere);
    }

    static Projection projection(View view, Model before, Model after) {
        return new Projection(name(view), before, after, before, after);
    }

    static final class Projection {
        private final Model before;
        private final Model after;
        private final Map<String, NodeChange> nodeChanges = new HashMap<>();
        private final Map<Edge, Change> edgeChanges = new HashMap<>();
        private final Graph graph;
        private Places afterPlaces;
        private Places beforePlaces;
        private Map<String, List<Node>> byFile;
        private Set<Edge> known;

        Projection(String view, Model before, Model after, Model codeBefore, Model codeAfter) {
            this.before = before;
            this.after = after;
            Diff diff = before == null ? new Diff(List.of(), List.of()) : ModelDiff.diff(before, after, codeBefore, codeAfter);
            diff.nodes().forEach(change -> nodeChanges.put(change.node().id(), change));
            diff.edges().forEach(change -> edgeChanges.put(change.edge(), change.change()));

            List<GraphNode> nodes = new ArrayList<>();
            after.nodes().forEach(node -> nodes.add(node(node, after, nodeChanges.get(node.id()))));
            diff.nodes().stream()
                    .filter(change -> change.change() == Change.REMOVED)
                    .forEach(change -> nodes.add(node(change.node(), before, change)));
            List<GraphEdge> edges = new ArrayList<>();
            after.edges().forEach(edge -> edges.add(edge(edge, edgeChanges.get(edge))));
            diff.edges().stream()
                    .filter(change -> change.change() == Change.REMOVED)
                    .map(EdgeChange::edge)
                    .forEach(edge -> edges.add(edge(edge, Change.REMOVED)));
            List<ChangeEntry> changes = DiffText.entries(diff, false).stream()
                    .map(entry -> new ChangeEntry(entry.target(), entry.to(), name(entry.change()), entry.line()))
                    .toList();
            graph = new Graph(view, nodes, edges, changes);
        }

        Graph graph() {
            return graph;
        }

        Details details(String id) {
            NodeChange change = nodeChanges.get(id);
            Model model = change != null && change.change() == Change.REMOVED ? before : after;
            List<Step> flow = model.flow(id);
            List<Step> previous = previousFlow(flow, change);
            return new Details(FlowText.lines(flow), flow.isEmpty() && previous.isEmpty() ? null : FlowChart.of(previous, flow));
        }

        List<GraphSite> sites(GraphEdge edge) {
            Edge key = new Edge(EdgeKind.valueOf(edge.kind().toUpperCase(Locale.ROOT)), edge.from(), edge.to());
            if (edgeChanges.get(key) == Change.REMOVED) {
                beforePlaces = beforePlaces == null ? new Places(before) : beforePlaces;
                return beforePlaces.of(key);
            }
            afterPlaces = afterPlaces == null ? new Places(after) : afterPlaces;
            return afterPlaces.of(key);
        }

        List<Node> inFile(String file) {
            if (byFile == null) {
                byFile = new HashMap<>();
                after.nodes().stream()
                        .filter(node -> node.location() != null)
                        .forEach(node -> byFile.computeIfAbsent(node.location().file(), k -> new ArrayList<>()).add(node));
            }
            return byFile.getOrDefault(file, List.of());
        }

        List<Node> containing(String file, int line) {
            return inFile(file).stream()
                    .filter(node -> node.location().line() <= line && line <= node.location().endLine())
                    .sorted(Comparator.comparingInt(Node::lines))
                    .toList();
        }

        List<GraphEdge> used(String file, int line) {
            Set<Edge> used = new TreeSet<>();
            known = known == null ? Set.copyOf(after.edges()) : known;
            for (Node node : inFile(file)) {
                calls(after.flow(node.id()), line, target -> {
                    Edge edge = new Edge(EdgeKind.CALL, node.id(), target);
                    if (known.contains(edge)) {
                        used.add(edge);
                    }
                });
            }
            for (Site site : after.sites()) {
                if (site.line() == line && site.file().equals(file) && !DECLARING.contains(site.kind())) {
                    used.add(site.edge());
                }
            }
            return used.stream().map(edge -> edge(edge, edgeChanges.get(edge))).toList();
        }

        private static void calls(List<Step> steps, int line, Consumer<String> target) {
            for (Step step : steps) {
                switch (step) {
                    case Step.Call call when call.line() == line && call.target() != null -> target.accept(call.target());
                    case Step.Branch branch -> branch.arms().forEach(arm -> calls(arm.steps(), line, target));
                    case Step.Loop loop -> calls(loop.steps(), line, target);
                    default -> {
                    }
                }
            }
        }

        private static List<Step> previousFlow(List<Step> flow, NodeChange change) {
            return change != null && change.change() == Change.CHANGED ? change.previousFlow() : flow;
        }

        private static GraphNode node(Node node, Model model, NodeChange change) {
            var location = node.location();
            List<Step> flow = model.flow(node.id());
            return new GraphNode(node.id(), name(node.kind()), node.name(), node.parent(),
                    location == null ? null : location.file(), location == null ? 0 : location.line(), node.lines(),
                    change == null ? null : name(change.change()), change == null ? null : change.previousId(),
                    !flow.isEmpty() || !previousFlow(flow, change).isEmpty(), location != null && Languages.isTest(location.file()));
        }

        private static GraphEdge edge(Edge edge, Change change) {
            return new GraphEdge(name(edge.kind()), edge.from(), edge.to(), change == null ? null : name(change));
        }
    }

    private static final class Places {
        private final Model model;
        private final Map<String, Node> nodes = new HashMap<>();
        private final Map<Edge, List<GraphSite>> dependencies = new HashMap<>();

        Places(Model model) {
            this.model = model;
            model.nodes().forEach(node -> nodes.put(node.id(), node));
            model.sites().forEach(site -> dependencies.computeIfAbsent(site.edge(), edge -> new ArrayList<>())
                    .add(new GraphSite(name(site.kind()), site.file(), site.line(), site.text())));
        }

        List<GraphSite> of(Edge edge) {
            Node from = nodes.get(edge.from());
            String file = from == null || from.location() == null ? null : from.location().file();
            return switch (edge.kind()) {
                case DEPENDENCY -> dependencies.getOrDefault(edge, List.of());
                case OVERRIDE -> {
                    if (file == null) {
                        yield List.of();
                    }
                    yield List.of(new GraphSite(name(SiteKind.DECLARATION), file, from.location().line(), ""));
                }
                case CALL -> {
                    List<GraphSite> sites = new ArrayList<>();
                    calls(model.flow(edge.from()), edge.to(), file, sites);
                    yield sites;
                }
            };
        }

        private static void calls(List<Step> steps, String target, String file, List<GraphSite> sites) {
            for (Step step : steps) {
                switch (step) {
                    case Step.Call call when target.equals(call.target()) ->
                            sites.add(new GraphSite(name(SiteKind.CALL), file, call.line(), call.text()));
                    case Step.Branch branch -> branch.arms().forEach(arm -> calls(arm.steps(), target, file, sites));
                    case Step.Loop loop -> calls(loop.steps(), target, file, sites);
                    default -> {
                    }
                }
            }
        }
    }
}

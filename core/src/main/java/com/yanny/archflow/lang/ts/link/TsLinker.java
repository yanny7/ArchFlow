package com.yanny.archflow.lang.ts.link;

import com.yanny.archflow.lang.ModelBuilder;
import com.yanny.archflow.lang.ts.facts.Export;
import com.yanny.archflow.lang.ts.facts.FieldFacts;
import com.yanny.archflow.lang.ts.facts.FlowFact;
import com.yanny.archflow.lang.ts.facts.FunctionFacts;
import com.yanny.archflow.lang.ts.facts.Import;
import com.yanny.archflow.lang.ts.facts.NamespaceFacts;
import com.yanny.archflow.lang.ts.facts.Param;
import com.yanny.archflow.lang.ts.facts.TsFacts;
import com.yanny.archflow.lang.ts.facts.TypeRef;
import com.yanny.archflow.lang.ts.facts.VariableFacts;
import com.yanny.archflow.lang.ts.link.TsIndex.Scope;
import com.yanny.archflow.lang.ts.link.TsIndex.Symbol;
import com.yanny.archflow.lang.ts.link.TsIndex.TypeInfo;
import com.yanny.archflow.model.Edge;
import com.yanny.archflow.model.EdgeKind;
import com.yanny.archflow.model.Location;
import com.yanny.archflow.model.Model;
import com.yanny.archflow.model.Node;
import com.yanny.archflow.model.NodeKind;
import com.yanny.archflow.model.Site;
import com.yanny.archflow.model.SiteKind;
import com.yanny.archflow.model.Step;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public final class TsLinker {
    private final TsIndex index;
    private final CallResolver resolver;
    private final ModelBuilder model = new ModelBuilder();
    private final Map<String, List<String>> containers = new HashMap<>();

    private TsLinker(TsIndex index) {
        this.index = index;
        this.resolver = new CallResolver(index);
    }

    public static Model link(List<TsFacts> facts) {
        TsLinker linker = new TsLinker(new TsIndex(facts));
        linker.packages();
        for (Scope module : linker.index.modules()) {
            Location location = new Location(module.file(), 1, module.module.lines());
            linker.container(module, new Node(module.id, NodeKind.MODULE, fileName(module.id), directory(module.id), location));
            linker.scope(module);
        }
        Set<Edge> dependencies = linker.model.edges();
        linker.index.modules().forEach(module -> linker.imports(module, dependencies));
        return linker.model.build();
    }

    private void packages() {
        Set<String> directories = new TreeSet<>();
        index.modules().forEach(module -> {
            String directory = directory(module.id);
            if (directory != null) {
                directories.add(directory);
            }
        });
        for (String directory : directories) {
            model.node(new Node(directory, NodeKind.PACKAGE, directory, enclosing(directory, directories), null));
        }
    }

    private static String enclosing(String directory, Set<String> directories) {
        for (int slash = directory.lastIndexOf('/'); slash > 0; slash = directory.lastIndexOf('/', slash - 1)) {
            String prefix = directory.substring(0, slash);
            if (directories.contains(prefix)) {
                return prefix;
            }
        }
        return null;
    }

    private static String directory(String file) {
        int slash = file.lastIndexOf('/');
        return slash < 0 ? null : file.substring(0, slash);
    }

    private static String fileName(String file) {
        return file.substring(file.lastIndexOf('/') + 1);
    }

    private void container(Scope scope, Node node) {
        model.node(node);
        containers.computeIfAbsent(scope.file(), k -> new ArrayList<>()).add(node.id());
    }

    private void scope(Scope scope) {
        for (NamespaceFacts namespace : scope.facts.namespaces()) {
            Scope inner = scope.namespaces.get(namespace.name());
            if (inner.facts == namespace.scope()) {
                container(inner, new Node(inner.id, NodeKind.MODULE, namespace.name(), scope.id, namespace.location()));
                scope(inner);
            }
        }
        for (TypeInfo type : scope.types.values()) {
            type(type);
        }
        for (VariableFacts variable : scope.variables.values()) {
            depend(scope.id, scope, variable.type(), SiteKind.FIELD, variable.name());
        }
        for (FunctionFacts function : scope.functions.values()) {
            String name = function.name().equals(FunctionFacts.STATIC_INIT) ? "module initializer" : function.name();
            method(scope.functionId(function), name, scope.id, function, new CallResolver.Context(scope, null));
        }
    }

    private void type(TypeInfo type) {
        container(type.scope(), new Node(type.id(), NodeKind.TYPE, type.facts().name(), type.scope().id, type.facts().location()));
        type.facts().supertypes().forEach(ref -> depend(type.id(), type.scope(), ref, SiteKind.SUPERTYPE, text(ref)));
        for (FieldFacts field : type.facts().fields()) {
            depend(type.id(), type.scope(), field.type(), SiteKind.FIELD, field.name());
        }
        for (FunctionFacts method : type.facts().methods()) {
            String id = type.methodId(method);
            String name = switch (method.name()) {
                case FunctionFacts.CONSTRUCTOR -> type.facts().name();
                case FunctionFacts.STATIC_INIT -> "static initializer";
                case FunctionFacts.INSTANCE_INIT -> "initializer";
                default -> method.name();
            };
            if (method(id, name, type.id(), method, new CallResolver.Context(type.scope(), type)) && method.overridable()) {
                index.overridden(type, method).forEach(hit -> model.edge(new Edge(EdgeKind.OVERRIDE, id, hit.id())));
            }
        }
    }

    private boolean method(String id, String name, String container, FunctionFacts function, CallResolver.Context context) {
        String signature = function.name() + "()";
        for (Param param : function.params()) {
            depend(container, context.scope(), param.type(), SiteKind.PARAMETER, param.name() + " of " + signature);
        }
        depend(container, context.scope(), function.returnType(), SiteKind.RETURN, "of " + signature);
        if (!model.node(new Node(id, NodeKind.METHOD, name, container, function.location()))) {
            return false;
        }
        if (!function.body().isEmpty()) {
            model.flow(id, steps(function.body(), context, container, id));
        }
        return true;
    }

    private static String text(TypeRef ref) {
        if (ref.name() != null) {
            return ref.name();
        }
        return String.join(" | ", ref.args().stream().map(TsLinker::text).toList());
    }

    private void depend(String from, Scope scope, TypeRef ref, SiteKind kind, String text) {
        if (ref == null) {
            return;
        }
        if (ref.name() != null && index.resolve(ref, scope) instanceof Symbol.Type(TypeInfo to)) {
            depend(from, to.id(), kind, scope.file(), ref.line(), text);
        }
        ref.args().forEach(arg -> depend(from, scope, arg, kind, text));
    }

    private void depend(String from, String to, SiteKind kind, String file, int line, String text) {
        if (!to.equals(from) && !from.startsWith(to + ".") && !to.startsWith(from + ".")) {
            Edge edge = new Edge(EdgeKind.DEPENDENCY, from, to);
            model.edge(edge);
            model.site(new Site(edge, kind, file, line, text));
        }
    }

    private void imports(Scope module, Set<Edge> dependencies) {
        List<String> inFile = containers.getOrDefault(module.file(), List.of());
        for (Import imp : module.module.imports()) {
            String target = target(module, imp);
            if (target == null || inFile.contains(target)) {
                continue;
            }
            String text = imp.local() == null ? imp.from() : imp.local() + " from " + imp.from();
            Set<String> users = new LinkedHashSet<>();
            for (String container : inFile) {
                if (dependencies.contains(new Edge(EdgeKind.DEPENDENCY, container, target))) {
                    users.add(container);
                }
            }
            if (users.isEmpty()) {
                users.add(module.id);
            }
            users.forEach(user -> depend(user, target, SiteKind.IMPORT, module.file(), imp.line(), text));
        }
        for (Export export : module.module.exports()) {
            Scope target = export.from() == null ? null : index.module(module.file(), export.from());
            if (target != null) {
                depend(module.id, target.id, SiteKind.IMPORT, module.file(), export.line(), "export from " + export.from());
            }
        }
    }

    private String target(Scope module, Import imp) {
        if (imp.imported() == null) {
            Scope target = index.module(module.file(), imp.from());
            return target == null ? null : target.id;
        }
        Symbol symbol = index.imported(module, imp, true);
        if (symbol == null) {
            symbol = index.imported(module, imp, false);
        }
        return switch (symbol) {
            case Symbol.Function function -> function.scope().id;
            case Symbol.Type type -> type.type().id();
            case Symbol.Namespace namespace -> namespace.scope().id;
            case Symbol.Variable variable -> variable.scope().id;
            case Symbol.External ignored -> null;
            case null -> null;
        };
    }

    private List<Step> steps(List<FlowFact> facts, CallResolver.Context context, String container, String method) {
        return facts.stream().map(fact -> step(fact, context, container, method)).toList();
    }

    private Step step(FlowFact fact, CallResolver.Context context, String container, String method) {
        return switch (fact) {
            case FlowFact.Call call -> {
                CallResolver.Target resolved = resolver.target(call, context);
                String target = resolved.id();
                if (target != null) {
                    model.edge(new Edge(EdgeKind.CALL, method, target));
                    String owner = target.contains("#") ? target.substring(0, target.indexOf('#')) : target;
                    depend(container, owner, SiteKind.CALL, context.scope().file(), call.line(), call.text());
                }
                yield new Step.Call(call.line(), target, call.text(), resolved.external());
            }
            case FlowFact.Branch branch -> new Step.Branch(branch.line(), branch.subject(), branch.arms().stream()
                    .map(arm -> new Step.Arm(arm.condition(), steps(arm.facts(), context, container, method)))
                    .toList());
            case FlowFact.Loop loop -> new Step.Loop(loop.line(), loop.header(), steps(loop.facts(), context, container, method));
            case FlowFact.Return ret -> new Step.Return(ret.line());
            case FlowFact.Throw thrown -> new Step.Throw(thrown.line(), thrown.text());
        };
    }
}

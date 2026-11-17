package com.yanny.archflow.lang.ts.link;

import com.yanny.archflow.lang.ModelBuilder;
import com.yanny.archflow.lang.ts.facts.Export;
import com.yanny.archflow.lang.ts.facts.FieldFacts;
import com.yanny.archflow.lang.FlowFact;
import com.yanny.archflow.lang.ts.facts.CallFact;
import com.yanny.archflow.lang.ts.facts.FunctionFacts;
import com.yanny.archflow.lang.ts.facts.Import;
import com.yanny.archflow.lang.ts.facts.NamespaceFacts;
import com.yanny.archflow.lang.ts.facts.Param;
import com.yanny.archflow.lang.ts.facts.Receiver;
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
import com.yanny.archflow.model.SiteKind;
import com.yanny.archflow.model.Step;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
        List<String> files = new ArrayList<>();
        linker.index.modules().forEach(module -> files.add(module.id));
        linker.model.directories(files, Set.of());
        for (Scope module : linker.index.modules()) {
            Location location = new Location(module.file(), 1, module.module.lines());
            linker.container(module, new Node(module.id, NodeKind.MODULE, fileName(module.id),
                    ModelBuilder.directory(module.id, Set.of()), location));
            linker.scope(module);
        }
        Set<Edge> dependencies = linker.model.edges();
        linker.index.modules().forEach(module -> linker.imports(module, dependencies));
        return linker.model.build();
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
        return method(id, name, container, container, function, context, List.of());
    }

    private boolean method(String id, String name, String parent, String container, FunctionFacts function,
                           CallResolver.Context context, List<String> enclosing) {
        String signature = function.name() + "()";
        for (Param param : function.params()) {
            depend(container, context.scope(), param.type(), SiteKind.PARAMETER, param.name() + " of " + signature);
        }
        depend(container, context.scope(), function.returnType(), SiteKind.RETURN, "of " + signature);
        if (!model.node(new Node(id, NodeKind.METHOD, name, parent, function.location()))) {
            return false;
        }
        List<String> methods = new ArrayList<>(enclosing);
        methods.add(id);
        if (!function.body().isEmpty()) {
            model.flow(id, steps(function.body(), context, container, methods));
        }
        for (FunctionFacts inner : function.nested()) {
            method(nestedId(id, inner.name()), inner.name(), id, container, inner, context, methods);
        }
        return true;
    }

    private static String nestedId(String method, String name) {
        return method + "$" + name + "()";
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
        model.depend(from, to, kind, file, line, text);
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

    private List<Step> steps(List<FlowFact<CallFact>> facts, CallResolver.Context context, String container, List<String> methods) {
        String method = methods.getLast();
        return ModelBuilder.steps(facts, fact -> {
            CallFact call = fact.call();
            CallResolver.Target resolved = call.receiver() instanceof Receiver.Local(int up)
                    ? new CallResolver.Target(nestedId(methods.get(methods.size() - 1 - up), call.name()), false)
                    : resolver.target(call, context);
            if (resolved.id() != null) {
                model.call(method, container, resolved.id(), context.scope().file(), fact.line(), call.text());
            }
            return new Step.Call(fact.line(), resolved.id(), call.text(), resolved.external());
        });
    }
}

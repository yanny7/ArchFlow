package com.yanny.archflow.lang.ts.link;

import com.yanny.archflow.lang.ts.facts.Export;
import com.yanny.archflow.lang.ts.facts.FieldFacts;
import com.yanny.archflow.lang.ts.facts.FunctionFacts;
import com.yanny.archflow.lang.ts.facts.Import;
import com.yanny.archflow.lang.ts.facts.ModuleFacts;
import com.yanny.archflow.lang.ts.facts.NamespaceFacts;
import com.yanny.archflow.lang.ts.facts.PackageFacts;
import com.yanny.archflow.lang.ts.facts.ScopeFacts;
import com.yanny.archflow.lang.ts.facts.TsFacts;
import com.yanny.archflow.lang.ts.facts.TypeFacts;
import com.yanny.archflow.lang.ts.facts.TypeRef;
import com.yanny.archflow.lang.ts.facts.VariableFacts;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

final class TsIndex {
    private static final List<String> EXTENSIONS = List.of(".ts", ".tsx", ".d.ts", ".js", ".jsx", ".mjs");

    static final class Scope {
        final String id;
        final ModuleFacts module;
        final Scope parent;
        final ScopeFacts facts;
        final Map<String, FunctionFacts> functions = new LinkedHashMap<>();
        final Map<String, TypeInfo> types = new LinkedHashMap<>();
        final Map<String, VariableFacts> variables = new LinkedHashMap<>();
        final Map<String, Scope> namespaces = new LinkedHashMap<>();
        final Map<String, Import> imports = new LinkedHashMap<>();

        Scope(String id, ModuleFacts module, Scope parent, ScopeFacts facts) {
            this.id = id;
            this.module = module;
            this.parent = parent;
            this.facts = facts;
        }

        String file() {
            return module.file();
        }

        String functionId(FunctionFacts function) {
            return id + "#" + function.name() + "()";
        }
    }

    record TypeInfo(String id, TypeFacts facts, Scope scope) {
        String methodId(FunctionFacts method) {
            return id + "#" + method.name() + "()";
        }

        FunctionFacts method(String name) {
            return facts.methods().stream().filter(m -> m.name().equals(name)).findFirst().orElse(null);
        }

        FieldFacts field(String name) {
            return facts.fields().stream().filter(f -> f.name().equals(name)).findFirst().orElse(null);
        }
    }

    sealed interface Symbol {
        record Function(Scope scope, FunctionFacts facts) implements Symbol {
            String id() {
                return scope.functionId(facts);
            }
        }

        record Type(TypeInfo type) implements Symbol {
        }

        record Namespace(Scope scope) implements Symbol {
        }

        record Variable(Scope scope, VariableFacts facts) implements Symbol {
        }

        record External() implements Symbol {
        }
    }

    static final Symbol EXTERNAL = new Symbol.External();

    record MethodHit(TypeInfo owner, FunctionFacts method) {
        String id() {
            return owner.methodId(method);
        }
    }

    private final Map<String, Scope> modules = new LinkedHashMap<>();
    private final List<PackageFacts> packages;
    private final Map<String, Optional<Scope>> resolved = new HashMap<>();
    private final Map<String, Optional<Symbol>> symbols = new HashMap<>();

    TsIndex(List<TsFacts> facts) {
        facts.stream()
                .filter(ModuleFacts.class::isInstance)
                .map(ModuleFacts.class::cast)
                .sorted(Comparator.comparing(ModuleFacts::file))
                .forEach(module -> {
                    Scope scope = scope(module.file(), module, null, module.scope());
                    module.imports().stream().filter(imp -> imp.local() != null).forEach(imp -> scope.imports.putIfAbsent(imp.local(), imp));
                    modules.put(module.file(), scope);
                });
        packages = facts.stream()
                .filter(PackageFacts.class::isInstance)
                .map(PackageFacts.class::cast)
                .filter(pkg -> pkg.name() != null)
                .sorted(Comparator.comparing((PackageFacts pkg) -> pkg.name().length()).reversed().thenComparing(PackageFacts::file))
                .toList();
    }

    private Scope scope(String id, ModuleFacts module, Scope parent, ScopeFacts facts) {
        Scope scope = new Scope(id, module, parent, facts);
        facts.functions().forEach(function -> scope.functions.putIfAbsent(function.name(), function));
        facts.variables().forEach(variable -> scope.variables.putIfAbsent(variable.name(), variable));
        for (TypeFacts type : facts.types()) {
            TypeInfo info = new TypeInfo(id + "." + type.name(), type, scope);
            scope.types.putIfAbsent(type.name(), info);
        }
        for (NamespaceFacts namespace : facts.namespaces()) {
            scope.namespaces.putIfAbsent(namespace.name(), scope(id + "." + namespace.name(), module, scope, namespace.scope()));
        }
        return scope;
    }

    Iterable<Scope> modules() {
        return modules.values();
    }

    Scope module(String from, String specifier) {
        String key = from + "\n" + specifier;
        Optional<Scope> cached = resolved.get(key);
        if (cached == null) {
            cached = Optional.ofNullable(findModule(from, specifier));
            resolved.put(key, cached);
        }
        return cached.orElse(null);
    }

    boolean external(String specifier) {
        return !relative(specifier) && !specifier.startsWith("/") && workspace(specifier) == null;
    }

    private Scope findModule(String from, String specifier) {
        if (relative(specifier)) {
            String base = normalize(directory(from) + "/" + specifier);
            return base == null ? null : candidate(base);
        }
        PackageFacts pkg = workspace(specifier);
        if (pkg == null) {
            return null;
        }
        String rest = specifier.substring(pkg.name().length());
        String directory = pkg.directory();
        if (!rest.isEmpty()) {
            return candidate(join(directory, rest.substring(1)));
        }
        if (pkg.entry() != null) {
            String entry = normalize(join(directory, pkg.entry()));
            Scope found = entry == null ? null : candidate(entry);
            if (found != null) {
                return found;
            }
        }
        return candidate(join(directory, "index"));
    }

    private PackageFacts workspace(String specifier) {
        return packages.stream()
                .filter(pkg -> specifier.equals(pkg.name()) || specifier.startsWith(pkg.name() + "/"))
                .findFirst()
                .orElse(null);
    }

    private Scope candidate(String base) {
        List<String> bases = new ArrayList<>();
        bases.add(base);
        for (String script : List.of(".js", ".jsx", ".mjs")) {
            if (base.endsWith(script)) {
                bases.add(base.substring(0, base.length() - script.length()));
            }
        }
        for (String path : bases) {
            if (modules.containsKey(path)) {
                return modules.get(path);
            }
            for (String extension : EXTENSIONS) {
                if (modules.containsKey(path + extension)) {
                    return modules.get(path + extension);
                }
            }
        }
        for (String extension : EXTENSIONS) {
            if (modules.containsKey(join(base, "index") + extension)) {
                return modules.get(join(base, "index") + extension);
            }
        }
        return null;
    }

    private static boolean relative(String specifier) {
        return specifier.equals(".") || specifier.equals("..") || specifier.startsWith("./") || specifier.startsWith("../");
    }

    private static String directory(String file) {
        int slash = file.lastIndexOf('/');
        return slash < 0 ? "" : file.substring(0, slash);
    }

    private static String join(String directory, String path) {
        return directory.isEmpty() ? path : directory + "/" + path;
    }

    private static String normalize(String path) {
        Deque<String> parts = new ArrayDeque<>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return null;
                }
                parts.removeLast();
            } else {
                parts.addLast(part);
            }
        }
        return String.join("/", parts);
    }

    Symbol value(Scope scope, String name) {
        return cached(scope, name, true);
    }

    Symbol type(Scope scope, String name) {
        return cached(scope, name, false);
    }

    private Symbol cached(Scope scope, String name, boolean value) {
        String key = scope.id + "\n" + name + "\n" + value;
        Optional<Symbol> cached = symbols.get(key);
        if (cached == null) {
            cached = Optional.ofNullable(lexical(scope, name, value, new HashSet<>()));
            symbols.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Symbol lexical(Scope scope, String name, boolean value, Set<String> visiting) {
        for (Scope current = scope; current != null; current = current.parent) {
            Symbol found = local(current, name, value, visiting);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private Symbol local(Scope scope, String name, boolean value, Set<String> visiting) {
        Symbol declared = declared(scope, name, value);
        if (declared != null) {
            return declared;
        }
        Import imp = scope.imports.get(name);
        return imp == null ? null : imported(scope, imp, value, visiting);
    }

    private static Symbol declared(Scope scope, String name, boolean value) {
        if (value) {
            FunctionFacts function = name.startsWith("<") ? null : scope.functions.get(name);
            if (function != null) {
                return new Symbol.Function(scope, function);
            }
            VariableFacts variable = scope.variables.get(name);
            if (variable != null) {
                return new Symbol.Variable(scope, variable);
            }
        }
        TypeInfo type = scope.types.get(name);
        Scope namespace = scope.namespaces.get(name);
        if (value && namespace != null) {
            return new Symbol.Namespace(namespace);
        }
        if (type != null) {
            return new Symbol.Type(type);
        }
        return namespace == null ? null : new Symbol.Namespace(namespace);
    }

    Symbol imported(Scope scope, Import imp, boolean value) {
        return imported(scope, imp, value, new HashSet<>());
    }

    private Symbol imported(Scope scope, Import imp, boolean value, Set<String> visiting) {
        Scope target = module(scope.file(), imp.from());
        if (target == null) {
            return external(imp.from()) ? EXTERNAL : null;
        }
        if (imp.imported() == null || imp.imported().equals(Import.NAMESPACE)) {
            Export assigned = target.module.exports().stream()
                    .filter(export -> export.name().equals(Export.ASSIGNMENT))
                    .findFirst()
                    .orElse(null);
            Symbol symbol = assigned == null || imp.imported() == null ? null : local(target, assigned.local(), value, visiting);
            return symbol != null ? symbol : new Symbol.Namespace(target);
        }
        return export(target, imp.imported(), value, visiting);
    }

    Symbol member(Scope scope, String name, boolean value) {
        return export(scope, name, value, new HashSet<>());
    }

    private Symbol export(Scope scope, String name, boolean value, Set<String> visiting) {
        if (!visiting.add(scope.id + "\n" + name + "\n" + value)) {
            return null;
        }
        List<Export> exports = scope.parent == null ? scope.module.exports() : List.of();
        for (Export export : exports) {
            boolean assigned = export.name().equals(Export.ASSIGNMENT) && name.equals(Import.DEFAULT);
            if (!export.name().equals(name) && !assigned) {
                continue;
            }
            if (export.from() == null) {
                return local(scope, export.local(), value, visiting);
            }
            Scope target = module(scope.file(), export.from());
            if (target == null) {
                return external(export.from()) ? EXTERNAL : null;
            }
            return export.local().equals(Export.ALL) ? new Symbol.Namespace(target) : export(target, export.local(), value, visiting);
        }
        Symbol declared = declared(scope, name, value);
        if (declared != null) {
            return declared;
        }
        for (Export export : exports) {
            Symbol found = null;
            if (export.name().equals(Export.ALL)) {
                Scope target = module(scope.file(), export.from());
                found = target == null ? null : export(target, name, value, visiting);
            } else if (export.name().equals(Export.ASSIGNMENT)) {
                Scope namespace = namespace(scope, export.local(), visiting);
                found = namespace == null ? null : export(namespace, name, value, visiting);
            }
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private Scope namespace(Scope scope, String name, Set<String> visiting) {
        Scope merged = scope.namespaces.get(name);
        if (merged != null) {
            return merged;
        }
        return local(scope, name, false, visiting) instanceof Symbol.Namespace(Scope found) ? found : null;
    }

    Symbol resolve(TypeRef ref, Scope scope) {
        if (ref == null || ref.name() == null) {
            return null;
        }
        String[] parts = ref.name().split("\\.");
        Symbol symbol = parts.length == 1 ? type(scope, parts[0]) : value(scope, parts[0]);
        for (int i = 1; i < parts.length && symbol != null; i++) {
            symbol = switch (symbol) {
                case Symbol.Namespace namespace -> member(namespace.scope(), parts[i], i < parts.length - 1);
                case Symbol.External external -> external;
                default -> null;
            };
        }
        return symbol;
    }

    List<MethodHit> overridden(TypeInfo type, FunctionFacts method) {
        List<MethodHit> overridden = new ArrayList<>();
        inHierarchy(type, current -> {
            FunctionFacts same = current == type ? null : current.method(method.name());
            if (same != null) {
                overridden.add(new MethodHit(current, same));
            }
            return null;
        });
        return overridden;
    }

    MethodHit method(TypeInfo type, String name) {
        return inHierarchy(type, current -> {
            FunctionFacts method = current.method(name);
            return method == null ? null : new MethodHit(current, method);
        });
    }

    <T> T inHierarchy(TypeInfo type, Function<TypeInfo, T> lookup) {
        Deque<TypeInfo> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(type);
        while (!queue.isEmpty()) {
            TypeInfo current = queue.poll();
            if (!seen.add(current.id())) {
                continue;
            }
            T found = lookup.apply(current);
            if (found != null) {
                return found;
            }
            for (TypeRef supertype : current.facts().supertypes()) {
                supertypes(supertype, current.scope(), queue);
            }
        }
        return null;
    }

    private void supertypes(TypeRef ref, Scope scope, Deque<TypeInfo> queue) {
        if (ref.name() == null) {
            ref.args().forEach(arg -> supertypes(arg, scope, queue));
        } else if (resolve(ref, scope) instanceof Symbol.Type(TypeInfo info)) {
            queue.add(info);
        }
    }
}

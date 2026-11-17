package com.yanny.archflow.lang.ts.extract;

import com.yanny.archflow.lang.treesitter.CaptureTree.Syn;
import com.yanny.archflow.lang.ts.facts.Export;
import com.yanny.archflow.lang.ts.facts.FieldFacts;
import com.yanny.archflow.lang.ts.facts.FunctionFacts;
import com.yanny.archflow.lang.ts.facts.Import;
import com.yanny.archflow.lang.ts.facts.ModuleFacts;
import com.yanny.archflow.lang.ts.facts.NamespaceFacts;
import com.yanny.archflow.lang.ts.facts.Param;
import com.yanny.archflow.lang.ts.facts.Receiver;
import com.yanny.archflow.lang.ts.facts.ScopeFacts;
import com.yanny.archflow.lang.ts.facts.TypeFacts;
import com.yanny.archflow.lang.ts.facts.TypeRef;
import com.yanny.archflow.lang.ts.facts.VariableFacts;
import com.yanny.archflow.model.Location;
import org.treesitter.TSNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.yanny.archflow.lang.ts.extract.Syntax.named;

final class ModuleReader {
    private static final String DEFAULT = "default";

    private final String file;
    private final Syntax syntax;
    private final List<Import> imports = new ArrayList<>();
    private final List<Export> exports = new ArrayList<>();

    ModuleReader(String file, Syntax syntax) {
        this.file = file;
        this.syntax = syntax;
    }

    ModuleFacts module(int lines) {
        ScopeFacts scope = scope(syntax.root.children);
        return new ModuleFacts(file, lines, imports, exports, scope);
    }

    private final class Scope {
        final Map<String, FunctionFacts> functions = new LinkedHashMap<>();
        final List<TypeFacts> types = new ArrayList<>();
        final List<VariableFacts> variables = new ArrayList<>();
        final List<NamespaceFacts> namespaces = new ArrayList<>();
        final List<Syn> init = new ArrayList<>();

        ScopeFacts facts() {
            initializer(functions, FunctionFacts.STATIC_INIT, init);
            return new ScopeFacts(List.copyOf(functions.values()), types, variables, namespaces);
        }
    }

    private ScopeFacts scope(List<Syn> items) {
        Scope scope = new Scope();
        items.forEach(item -> declaration(item, scope));
        return scope.facts();
    }

    private void declaration(Syn syn, Scope scope) {
        switch (syn.kind) {
            case "import" -> importStatement(syn.node);
            case "export" -> export(syn, scope);
            case "function", "signature" -> add(scope.functions, function(syn, name(syn.node, DEFAULT), syn.children, null));
            case "class" -> scope.types.add(classType(syn, name(syn.node, DEFAULT)));
            case "interface" -> scope.types.add(interfaceType(syn));
            case "alias" -> scope.types.add(aliasType(syn));
            case "enum" -> scope.types.add(new TypeFacts(name(syn.node, DEFAULT), location(syn), null, List.of(), List.of(), List.of()));
            case "namespace" -> scope.namespaces.add(new NamespaceFacts(name(syn.node, DEFAULT), location(syn), scope(syn.children)));
            case "variable" -> variable(syn, scope);
            default -> scope.init.add(syn);
        }
    }

    private void importStatement(TSNode node) {
        int line = syntax.line(node);
        TSNode require = named(node, "import_require_clause");
        TSNode source = syntax.field(require != null ? require : node, "source");
        if (source == null) {
            return;
        }
        String from = syntax.string(source);
        if (require != null) {
            TSNode local = named(require, "identifier");
            imports.add(new Import(local == null ? null : syntax.text(local), Import.NAMESPACE, from, line));
            return;
        }
        TSNode clause = named(node, "import_clause");
        if (clause == null) {
            imports.add(new Import(null, null, from, line));
            return;
        }
        for (TSNode part : named(clause)) {
            switch (part.getType()) {
                case "identifier" -> imports.add(new Import(syntax.text(part), Import.DEFAULT, from, line));
                case "namespace_import" -> {
                    TSNode local = named(part, "identifier");
                    if (local != null) {
                        imports.add(new Import(syntax.text(local), Import.NAMESPACE, from, line));
                    }
                }
                case "named_imports" -> {
                    for (TSNode specifier : named(part)) {
                        TSNode name = syntax.field(specifier, "name");
                        TSNode alias = syntax.field(specifier, "alias");
                        if (name != null) {
                            imports.add(new Import(syntax.text(alias != null ? alias : name), syntax.text(name), from, line));
                        }
                    }
                }
                default -> {
                }
            }
        }
    }

    private void export(Syn syn, Scope scope) {
        TSNode node = syn.node;
        int line = syn.line;
        TSNode source = syntax.field(node, "source");
        String from = source == null ? null : syntax.string(source);
        TSNode declaration = syntax.field(node, "declaration");
        TSNode value = syntax.field(node, "value");
        TSNode body = declaration != null ? declaration : value;
        boolean isDefault = body != null && Syntax.hasToken(node, DEFAULT, body.getStartByte());
        if (declaration != null) {
            if (isDefault) {
                exports.add(new Export(DEFAULT, name(declaration, DEFAULT), null, line));
            }
            syn.children.forEach(child -> declaration(child, scope));
            return;
        }
        if (value != null) {
            Syn child = syn.at(value);
            if (value.getType().equals("identifier")) {
                exports.add(new Export(DEFAULT, syntax.text(value), null, line));
            } else if (child != null && child.kind.equals("lambda")) {
                String name = name(value, DEFAULT);
                exports.add(new Export(DEFAULT, name, null, line));
                add(scope.functions, function(child, name, child.children, child));
            } else if (child != null && child.kind.equals("class")) {
                String name = name(value, DEFAULT);
                exports.add(new Export(DEFAULT, name, null, line));
                scope.types.add(classType(child, name));
            } else {
                scope.init.addAll(syn.children);
            }
            return;
        }
        TSNode clause = named(node, "export_clause");
        TSNode namespace = named(node, "namespace_export");
        if (clause != null) {
            for (TSNode specifier : named(clause)) {
                TSNode name = syntax.field(specifier, "name");
                TSNode alias = syntax.field(specifier, "alias");
                if (name != null) {
                    exports.add(new Export(syntax.text(alias != null ? alias : name), syntax.text(name), from, line));
                }
            }
        } else if (namespace != null) {
            TSNode name = namespace.getNamedChildCount() == 0 ? null : namespace.getNamedChild(0);
            if (name != null && from != null) {
                exports.add(new Export(syntax.text(name), Export.ALL, from, line));
            }
        } else if (from != null) {
            exports.add(new Export(Export.ALL, null, from, line));
        } else if (named(node, "identifier") != null) {
            exports.add(new Export(Export.ASSIGNMENT, syntax.text(named(node, "identifier")), null, line));
        }
    }

    private void variable(Syn syn, Scope scope) {
        TSNode name = syntax.field(syn.node, "name");
        TSNode value = syntax.field(syn.node, "value");
        if (name == null || !name.getType().equals("identifier")) {
            scope.init.add(syn);
            return;
        }
        if (value != null && (syn.contains("lambda") || syn.contains("method"))) {
            Syn lambda = syn.at(value);
            Syn primary = lambda != null && lambda.kind.equals("lambda") && lambda.end == value.getEndByte() ? lambda : null;
            add(scope.functions, function(syn, primary, syntax.text(name)));
            return;
        }
        TypeRef type = syntax.ref(syntax.field(syn.node, "type"));
        Receiver inferred = value == null ? new Receiver.Unknown() : FlowReader.receiver(syntax, value);
        scope.variables.add(new VariableFacts(syntax.text(name), type, inferred));
        if (!syn.children.isEmpty()) {
            scope.init.add(syn);
        }
    }

    private FunctionFacts function(Syn holder, Syn lambda, String name) {
        TSNode node = lambda == null ? null : lambda.node;
        TSNode parameters = node == null ? null : syntax.parameters(node);
        TypeRef returnType = node == null ? null : syntax.ref(syntax.field(node, "return_type"));
        FlowReader.Body body = FlowReader.read(syntax, file, parameters, holder.children, lambda);
        return new FunctionFacts(name, syntax.params(parameters), returnType, location(holder), false, body.flow(), body.nested());
    }

    private FunctionFacts function(Syn syn, String name, List<Syn> items, Syn primary) {
        TSNode parameters = syntax.parameters(syn.node);
        TypeRef returnType = syntax.ref(syntax.field(syn.node, "return_type"));
        boolean declared = syntax.field(syn.node, "body") == null;
        FlowReader.Body body = declared ? new FlowReader.Body(List.of(), List.of())
                : FlowReader.read(syntax, file, parameters, items, primary);
        return new FunctionFacts(name, syntax.params(parameters), returnType, location(syn), declared, body.flow(), body.nested());
    }

    private static void add(Map<String, FunctionFacts> functions, FunctionFacts function) {
        FunctionFacts old = functions.get(function.name());
        if (old == null || old.declared() && !function.declared()) {
            functions.put(function.name(), function);
        }
    }

    private TypeFacts classType(Syn syn, String name) {
        TypeRef superclass = null;
        List<TypeRef> interfaces = new ArrayList<>();
        TSNode heritage = named(syn.node, "class_heritage");
        if (heritage != null) {
            for (TSNode clause : named(heritage)) {
                if (clause.getType().equals("extends_clause")) {
                    superclass = syntax.expressionRef(syntax.field(clause, "value"), syntax.field(clause, "type_arguments"));
                } else if (clause.getType().equals("implements_clause")) {
                    interfaces.addAll(syntax.refs(named(clause)));
                }
            }
        }
        List<FieldFacts> fields = new ArrayList<>();
        Map<String, FunctionFacts> methods = new LinkedHashMap<>();
        List<Syn> staticInit = new ArrayList<>();
        List<Syn> instanceInit = new ArrayList<>();
        for (Syn member : syn.children) {
            TSNode memberName = syntax.field(member.node, "name");
            List<Syn> items = memberName == null ? member.children
                    : member.children.stream().filter(child -> child.start >= memberName.getStartByte()).toList();
            switch (member.kind) {
                case "method", "method_signature" -> {
                    FunctionFacts method = function(member, methodName(member.node, memberName), items, null);
                    add(methods, method);
                    if (method.name().equals(FunctionFacts.CONSTRUCTOR)) {
                        method.params().stream().filter(Param::property).forEach(p -> fields.add(new FieldFacts(p.name(), p.type())));
                    }
                }
                case "field" -> {
                    if (memberName == null) {
                        continue;
                    }
                    String fieldName = syntax.text(memberName);
                    TSNode value = syntax.field(member.node, "value");
                    if (value != null && (member.contains("lambda") || member.contains("method"))) {
                        Syn lambda = member.at(value);
                        Syn primary = lambda != null && lambda.kind.equals("lambda") && lambda.end == value.getEndByte() ? lambda : null;
                        add(methods, function(member, primary, fieldName));
                        continue;
                    }
                    TypeRef declared = syntax.ref(syntax.field(member.node, "type"));
                    if (declared == null && value != null && value.getType().equals("new_expression")) {
                        declared = syntax.expressionRef(syntax.field(value, "constructor"), syntax.field(value, "type_arguments"));
                    }
                    fields.add(new FieldFacts(fieldName, declared));
                    if (!items.isEmpty()) {
                        (Syntax.hasToken(member.node, "static", memberName.getStartByte()) ? staticInit : instanceInit).addAll(items);
                    }
                }
                case "static_block" -> staticInit.addAll(member.children);
                default -> {
                }
            }
        }
        initializer(methods, FunctionFacts.STATIC_INIT, staticInit);
        initializer(methods, FunctionFacts.INSTANCE_INIT, instanceInit);
        return new TypeFacts(name, location(syn), superclass, interfaces, fields, List.copyOf(methods.values()));
    }

    private String methodName(TSNode node, TSNode name) {
        if (name == null) {
            return "…";
        }
        String text = syntax.collapsed(name);
        if (Syntax.hasToken(node, "get", name.getStartByte())) {
            return "get " + text;
        }
        if (Syntax.hasToken(node, "set", name.getStartByte())) {
            return "set " + text;
        }
        return text;
    }

    private TypeFacts interfaceType(Syn syn) {
        List<TypeRef> interfaces = new ArrayList<>();
        TSNode extending = named(syn.node, "extends_type_clause");
        if (extending != null) {
            interfaces.addAll(syntax.refs(named(extending)));
        }
        return members(syn, interfaces);
    }

    private TypeFacts aliasType(Syn syn) {
        TSNode value = syntax.field(syn.node, "value");
        TypeRef aliased = value == null || value.getType().equals("object_type") ? null : syntax.ref(value);
        return members(syn, aliased == null ? List.of() : List.of(aliased));
    }

    private TypeFacts members(Syn syn, List<TypeRef> interfaces) {
        List<FieldFacts> fields = new ArrayList<>();
        Map<String, FunctionFacts> methods = new LinkedHashMap<>();
        for (Syn member : syn.children) {
            TSNode memberName = syntax.field(member.node, "name");
            if (memberName == null) {
                continue;
            }
            switch (member.kind) {
                case "property" -> fields.add(new FieldFacts(syntax.collapsed(memberName), syntax.ref(syntax.field(member.node, "type"))));
                case "method_signature" -> add(methods, function(member, methodName(member.node, memberName), List.of(), null));
                default -> {
                }
            }
        }
        return new TypeFacts(name(syn.node, DEFAULT), location(syn), null, interfaces, fields, List.copyOf(methods.values()));
    }

    private void initializer(Map<String, FunctionFacts> functions, String name, List<Syn> items) {
        if (items.isEmpty()) {
            return;
        }
        FlowReader.Body body = FlowReader.read(syntax, file, null, items, null);
        if (!body.flow().isEmpty() || !body.nested().isEmpty()) {
            Location location = new Location(file, items.getFirst().line, items.getLast().endLine);
            functions.put(name, new FunctionFacts(name, List.of(), null, location, false, body.flow(), body.nested()));
        }
    }

    private String name(TSNode node, String fallback) {
        TSNode name = syntax.field(node, "name");
        return name == null ? fallback : syntax.collapsed(name);
    }

    private Location location(Syn syn) {
        return new Location(file, syn.line, syn.endLine);
    }
}

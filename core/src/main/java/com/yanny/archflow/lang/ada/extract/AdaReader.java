package com.yanny.archflow.lang.ada.extract;

import com.yanny.archflow.lang.FlowFact;
import com.yanny.archflow.lang.ada.facts.AdaFacts;
import com.yanny.archflow.lang.ada.facts.CallFact;
import com.yanny.archflow.lang.ada.facts.Declaration;
import com.yanny.archflow.lang.ada.facts.InstanceFacts;
import com.yanny.archflow.lang.ada.facts.ObjectFacts;
import com.yanny.archflow.lang.ada.facts.PackageFacts;
import com.yanny.archflow.lang.ada.facts.RenamingFacts;
import com.yanny.archflow.lang.ada.facts.SubprogramFacts;
import com.yanny.archflow.lang.ada.facts.SubprogramFacts.Param;
import com.yanny.archflow.lang.ada.facts.TypeFacts;
import com.yanny.archflow.lang.ada.facts.UnitFacts;
import com.yanny.archflow.lang.treesitter.CaptureTree.Syn;
import com.yanny.archflow.model.Location;
import org.treesitter.TSNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.yanny.archflow.lang.treesitter.CaptureTree.hasToken;
import static com.yanny.archflow.lang.treesitter.CaptureTree.named;

final class AdaReader {
    private static final Set<String> DECLARATIONS = Set.of("package", "package_body", "generic", "subprogram", "subprogram_body",
            "subprogram_renaming", "package_renaming", "instantiation", "type", "task", "protected", "task_body",
            "protected_body", "stub", "use", "with", "entry", "component");

    private final String file;
    private final AdaSyntax syntax;

    AdaReader(String file, AdaSyntax syntax) {
        this.file = file;
        this.syntax = syntax;
    }

    AdaFacts read() {
        List<UnitFacts> units = new ArrayList<>();
        List<UnitFacts.Context> withs = new ArrayList<>();
        List<String> uses = new ArrayList<>();
        for (Syn syn : syntax.root.children) {
            if (syn.kind.equals("unit")) {
                UnitFacts unit = unit(syn, withs, uses);
                if (unit != null) {
                    units.add(unit);
                    withs = new ArrayList<>();
                    uses = new ArrayList<>();
                }
            }
        }
        return new AdaFacts(file, units);
    }

    private UnitFacts unit(Syn syn, List<UnitFacts.Context> withs, List<String> uses) {
        String parent = null;
        Declaration item = null;
        for (Syn child : syn.children) {
            switch (child.kind) {
                case "with" -> names(child.node).forEach(name -> withs.add(new UnitFacts.Context(name, child.line)));
                case "use" -> uses.addAll(uses(child.node));
                case "subunit" -> {
                    parent = syntax.dotted(syntax.field(child.node, "parent_unit_name"));
                    for (Syn body : child.children) {
                        List<Declaration> declarations = declarations(body);
                        if (!declarations.isEmpty()) {
                            item = declarations.getFirst();
                            break;
                        }
                    }
                }
                default -> {
                    List<Declaration> declarations = declarations(child);
                    if (item == null && !declarations.isEmpty()) {
                        item = declarations.getFirst();
                    }
                }
            }
        }
        return item == null ? null : new UnitFacts(parent, withs, uses, item);
    }

    private List<String> names(TSNode clause) {
        List<String> names = new ArrayList<>();
        for (TSNode child : named(clause)) {
            String name = syntax.dotted(child);
            if (name != null) {
                names.add(name);
            }
        }
        return names;
    }

    private List<String> uses(TSNode clause) {
        return syntax.field(clause, "is_type") != null ? List.of() : names(clause);
    }

    private List<Declaration> declarations(Syn syn) {
        TSNode node = syn.node;
        return switch (syn.kind) {
            case "package" -> List.of(pkg(syn, false, false));
            case "package_body" -> List.of(pkg(syn, true, false));
            case "generic" -> {
                for (Syn inner : syn.children) {
                    if (inner.kind.equals("package")) {
                        yield List.of(pkg(inner, false, true));
                    }
                    if (inner.kind.equals("subprogram")) {
                        yield List.of(subprogram(inner, false, true));
                    }
                }
                TSNode specification = syntax.specification(node);
                yield specification == null ? List.of() : List.of(new SubprogramFacts(syntax.name(specification),
                        syntax.params(specification), syntax.result(specification), location(syn), false, true, null, List.of()));
            }
            case "subprogram" -> List.of(subprogram(syn, false, false));
            case "subprogram_body" -> List.of(subprogram(syn, true, false));
            case "subprogram_renaming" -> {
                TSNode specification = syntax.specification(node);
                String name = specification == null ? null : syntax.name(specification);
                yield name == null ? List.of() : List.of(new SubprogramFacts(name, syntax.params(specification),
                        syntax.result(specification), location(syn), false, false,
                        syntax.dotted(syntax.field(node, "callable_entity_name")), List.of()));
            }
            case "package_renaming" -> {
                String name = syntax.name(node);
                String renamed = syntax.dotted(syntax.field(node, "package_name"));
                yield name == null || renamed == null ? List.of() : List.of(new RenamingFacts(name, renamed, syn.line));
            }
            case "instantiation" -> {
                String name = syntax.name(node);
                TSNode generic = syntax.field(node, "generic_name");
                String genericName = generic == null ? null
                        : syntax.dotted(generic.getType().equals("function_call") ? syntax.field(generic, "name") : generic);
                boolean subprogram = !hasToken(node, "package", node.getEndByte());
                yield name == null || genericName == null ? List.of()
                        : List.of(new InstanceFacts(name, genericName, subprogram, syn.line));
            }
            case "type" -> {
                for (Syn inner : syn.children) {
                    if (inner.kind.equals("task") || inner.kind.equals("protected")) {
                        yield List.of(concurrent(inner));
                    }
                }
                TypeFacts type = type(syn);
                yield type == null ? List.of() : List.of(type);
            }
            case "task", "protected" -> List.of(concurrent(syn));
            case "object" -> {
                for (Syn inner : syn.children) {
                    if (inner.kind.equals("task") || inner.kind.equals("protected")) {
                        yield List.of(concurrent(inner));
                    }
                }
                String type = syntax.subtype(node);
                List<Declaration> objects = new ArrayList<>();
                syntax.objectNames(node).forEach(name -> objects.add(new ObjectFacts(name, type, syn.line)));
                yield objects;
            }
            case "task_body" -> {
                String name = syntax.name(node);
                SubprogramFacts body = new SubprogramFacts(SubprogramFacts.TASK_BODY, List.of(), null, location(syn), true, false, null,
                        AdaFlow.read(syntax, List.of(), syn.children));
                yield name == null ? List.of() : List.of(new TypeFacts(name, TypeFacts.Kind.TASK, null, List.of(), location(syn),
                        List.of(), List.of(body), true));
            }
            case "protected_body" -> {
                String name = syntax.name(node);
                List<SubprogramFacts> operations = new ArrayList<>();
                for (Syn inner : syn.children) {
                    if (inner.kind.equals("subprogram_body")) {
                        operations.add(subprogram(inner, true, false));
                    } else if (inner.kind.equals("entry_body")) {
                        String entry = syntax.name(inner.node);
                        if (entry != null) {
                            operations.add(new SubprogramFacts(entry, syntax.params(inner.node), null, location(inner), true, false, null,
                                    AdaFlow.read(syntax, syntax.params(inner.node), inner.children)));
                        }
                    }
                }
                yield name == null ? List.of() : List.of(new TypeFacts(name, TypeFacts.Kind.PROTECTED, null, List.of(), location(syn),
                        List.of(), operations, true));
            }
            case "stub" -> {
                TSNode stub = named(node, "subprogram_body_stub");
                TSNode specification = stub == null ? null : syntax.specification(stub);
                String name = specification == null ? null : syntax.name(specification);
                yield name == null ? List.of() : List.of(new SubprogramFacts(name, syntax.params(specification),
                        syntax.result(specification), location(syn), false, false, null, List.of()));
            }
            default -> List.of();
        };
    }

    private PackageFacts pkg(Syn syn, boolean body, boolean generic) {
        String name = syntax.name(syn.node);
        List<Declaration> declarations = new ArrayList<>();
        List<String> uses = new ArrayList<>();
        List<Syn> statements = new ArrayList<>();
        for (Syn child : syn.children) {
            if (child.kind.equals("use")) {
                uses.addAll(uses(child.node));
            } else if (child.kind.equals("object")) {
                declarations.addAll(declarations(child));
                if (body && !child.children.isEmpty()) {
                    statements.add(child);
                }
            } else if (DECLARATIONS.contains(child.kind)) {
                declarations.addAll(declarations(child));
            } else if (body) {
                statements.add(child);
            }
        }
        List<FlowFact<CallFact>> init = statements.isEmpty() ? List.of() : AdaFlow.read(syntax, List.of(), statements);
        Location initLocation = statements.isEmpty() ? null
                : new Location(file, statements.getFirst().line, statements.getLast().endLine);
        return new PackageFacts(name == null ? "?" : name, body, generic, location(syn), declarations, uses, init, initLocation);
    }

    private SubprogramFacts subprogram(Syn syn, boolean body, boolean generic) {
        TSNode specification = syntax.specification(syn.node);
        String name = specification == null ? "?" : syntax.name(specification);
        List<Param> params = syntax.params(specification);
        int after = specification == null ? syn.start : specification.getEndByte();
        List<Syn> items = syn.children.stream().filter(child -> child.start >= after).toList();
        return new SubprogramFacts(name, params, syntax.result(specification), location(syn), body, generic, null,
                body ? AdaFlow.read(syntax, params, items) : List.of());
    }

    private TypeFacts concurrent(Syn syn) {
        boolean task = syn.kind.equals("task");
        String name = syntax.name(syn.node);
        List<SubprogramFacts> operations = new ArrayList<>();
        List<TypeFacts.Component> components = new ArrayList<>();
        for (Syn inner : syn.children) {
            switch (inner.kind) {
                case "entry" -> {
                    String entry = syntax.name(inner.node);
                    if (entry != null) {
                        operations.add(new SubprogramFacts(entry, syntax.params(inner.node), null, location(inner), false, false, null, List.of()));
                    }
                }
                case "subprogram" -> operations.add(subprogram(inner, false, false));
                case "component" -> components.addAll(components(inner));
                default -> {
                }
            }
        }
        return new TypeFacts(name == null ? "?" : name, task ? TypeFacts.Kind.TASK : TypeFacts.Kind.PROTECTED, null, List.of(),
                location(syn), components, operations, false);
    }

    private TypeFacts type(Syn syn) {
        TSNode node = syn.node;
        TSNode identifier = named(node, "identifier");
        if (identifier == null) {
            return null;
        }
        String name = syntax.text(identifier);
        TypeFacts.Kind kind = TypeFacts.Kind.OTHER;
        String parent = null;
        List<String> progenitors = new ArrayList<>();
        switch (node.getType()) {
            case "private_type_declaration" -> kind = hasToken(node, "tagged", node.getEndByte()) ? TypeFacts.Kind.TAGGED : TypeFacts.Kind.OTHER;
            case "private_extension_declaration" -> {
                kind = TypeFacts.Kind.TAGGED;
                parent = syntax.subtype(node);
                progenitors.addAll(progenitors(node, identifier));
            }
            default -> {
                for (TSNode definition : named(node)) {
                    switch (definition.getType()) {
                        case "record_type_definition" ->
                                kind = hasToken(definition, "tagged", definition.getEndByte()) ? TypeFacts.Kind.TAGGED : TypeFacts.Kind.RECORD;
                        case "derived_type_definition" -> {
                            parent = syntax.subtype(definition);
                            progenitors.addAll(progenitors(definition, null));
                            kind = named(definition, "record_extension_part") != null || !progenitors.isEmpty()
                                    ? TypeFacts.Kind.TAGGED : TypeFacts.Kind.OTHER;
                        }
                        case "interface_type_definition" -> {
                            kind = TypeFacts.Kind.INTERFACE;
                            progenitors.addAll(progenitors(definition, null));
                        }
                        case "access_to_object_definition" -> parent = syntax.subtype(definition);
                        default -> {
                        }
                    }
                }
            }
        }
        List<TypeFacts.Component> components = new ArrayList<>(discriminants(node));
        for (Syn inner : syn.children) {
            if (inner.kind.equals("component")) {
                components.addAll(components(inner));
            }
        }
        return new TypeFacts(name, kind, parent, progenitors, location(syn), components, List.of(), false);
    }

    private List<String> progenitors(TSNode node, TSNode skip) {
        List<String> progenitors = new ArrayList<>();
        boolean afterAnd = false;
        for (int i = 0; i < node.getChildCount(); i++) {
            TSNode child = node.getChild(i);
            if (child.getType().equals("and")) {
                afterAnd = true;
            } else if (afterAnd && node.getFieldNameForChild(i) == null
                    && (child.getType().equals("identifier") || child.getType().equals("selected_component"))
                    && (skip == null || child.getStartByte() != skip.getStartByte())) {
                progenitors.add(syntax.dotted(child));
            }
        }
        return progenitors;
    }

    private List<TypeFacts.Component> discriminants(TSNode type) {
        List<TypeFacts.Component> discriminants = new ArrayList<>();
        TSNode part = named(type, "known_discriminant_part");
        TSNode list = part == null ? null : named(part, "discriminant_specification_list");
        if (list != null) {
            for (TSNode specification : named(list)) {
                String subtype = syntax.subtype(specification);
                int line = syntax.line(specification);
                syntax.objectNames(specification).forEach(name -> discriminants.add(new TypeFacts.Component(name, subtype, line)));
            }
        }
        return discriminants;
    }

    private List<TypeFacts.Component> components(Syn syn) {
        TSNode definition = named(syn.node, "component_definition");
        String type = definition == null ? null : syntax.subtype(definition);
        List<TypeFacts.Component> components = new ArrayList<>();
        syntax.objectNames(syn.node).forEach(name -> components.add(new TypeFacts.Component(name, type, syn.line)));
        return components;
    }

    private Location location(Syn syn) {
        return new Location(file, syn.line, syn.endLine);
    }
}

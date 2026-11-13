package com.yanny.archflow.lang.ts.extract;

import com.yanny.archflow.lang.treesitter.CaptureTree;
import com.yanny.archflow.lang.treesitter.Grammar;
import com.yanny.archflow.lang.ts.facts.Param;
import com.yanny.archflow.lang.ts.facts.TypeRef;
import org.treesitter.TSNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class Syntax extends CaptureTree {
    Syntax(byte[] source, TSNode rootNode, Grammar grammar) {
        super(source, rootNode, grammar);
    }

    String unparenthesized(TSNode node) {
        if (node.getType().equals("parenthesized_expression") && node.getNamedChildCount() == 1) {
            return collapsed(node.getNamedChild(0));
        }
        return collapsed(node);
    }

    TSNode parameters(TSNode node) {
        TSNode params = field(node, "parameters");
        return params != null ? params : field(node, "parameter");
    }

    TypeRef ref(TSNode node) {
        if (node == null) {
            return null;
        }
        return switch (node.getType()) {
            case "type_annotation", "parenthesized_type", "readonly_type", "optional_type", "rest_type" ->
                    node.getNamedChildCount() == 0 ? null : ref(node.getNamedChild(0));
            case "type_identifier", "nested_type_identifier" -> new TypeRef(collapsed(node), List.of(), line(node));
            case "generic_type" -> {
                TSNode name = field(node, "name");
                TSNode args = field(node, "type_arguments");
                yield name == null ? null : new TypeRef(collapsed(name), args == null ? List.of() : refs(named(args)), line(node));
            }
            case "array_type" -> {
                TypeRef element = node.getNamedChildCount() == 0 ? null : ref(node.getNamedChild(0));
                yield element == null ? null : new TypeRef(TypeRef.ARRAY, List.of(element), line(node));
            }
            case "predefined_type", "literal_type", "this_type", "type_query", "template_literal_type", "index_type_query",
                 "identifier", "property_identifier", "type_predicate_annotation", "asserts_annotation" -> null;
            default -> {
                List<TypeRef> parts = refs(named(node));
                yield parts.isEmpty() ? null : parts.size() == 1 ? parts.getFirst() : new TypeRef(null, parts, line(node));
            }
        };
    }

    List<TypeRef> refs(List<TSNode> nodes) {
        List<TypeRef> refs = new ArrayList<>();
        for (TSNode node : nodes) {
            TypeRef ref = ref(node);
            if (ref != null) {
                refs.add(ref);
            }
        }
        return refs;
    }

    TypeRef expressionRef(TSNode expression, TSNode typeArguments) {
        String name = dotted(expression);
        return name == null ? null
                : new TypeRef(name, typeArguments == null ? List.of() : refs(named(typeArguments)), line(expression));
    }

    String dotted(TSNode node) {
        if (node == null) {
            return null;
        }
        return switch (node.getType()) {
            case "identifier", "type_identifier", "nested_identifier", "nested_type_identifier" -> collapsed(node);
            case "member_expression" -> {
                String object = dotted(field(node, "object"));
                TSNode property = field(node, "property");
                yield object == null || property == null ? null : object + "." + text(property);
            }
            default -> null;
        };
    }

    List<Param> params(TSNode parameters) {
        if (parameters == null) {
            return List.of();
        }
        if (parameters.getType().equals("identifier")) {
            return List.of(new Param(text(parameters), null, false));
        }
        List<Param> params = new ArrayList<>();
        for (TSNode param : named(parameters)) {
            TSNode pattern = field(param, "pattern");
            if (pattern == null || pattern.getType().equals("this")) {
                continue;
            }
            String name = switch (pattern.getType()) {
                case "identifier" -> text(pattern);
                case "rest_pattern" -> pattern.getNamedChildCount() == 1 ? collapsed(pattern.getNamedChild(0)) : collapsed(pattern);
                default -> collapsed(pattern);
            };
            boolean property = named(param, "accessibility_modifier") != null
                    || hasToken(param, "readonly", pattern.getStartByte());
            params.add(new Param(name, ref(field(param, "type")), property));
        }
        return params;
    }

    void names(TSNode pattern, Consumer<String> out) {
        if (pattern == null) {
            return;
        }
        switch (pattern.getType()) {
            case "identifier", "shorthand_property_identifier_pattern" -> out.accept(text(pattern));
            case "assignment_pattern", "object_assignment_pattern" -> names(field(pattern, "left"), out);
            case "pair_pattern" -> names(field(pattern, "value"), out);
            case "object_pattern", "array_pattern", "rest_pattern" -> named(pattern).forEach(child -> names(child, out));
            default -> {
            }
        }
    }

    String compact(TSNode node) {
        if (node == null) {
            return "…";
        }
        return switch (node.getType()) {
            case "identifier", "property_identifier", "private_property_identifier", "this", "super" -> text(node);
            case "member_expression" -> compact(field(node, "object")) + "." + text(field(node, "property"));
            case "call_expression" -> compact(field(node, "function")) + "()";
            case "new_expression" -> "new " + compact(field(node, "constructor")) + "()";
            case "parenthesized_expression", "non_null_expression", "as_expression", "satisfies_expression", "await_expression" ->
                    node.getNamedChildCount() == 0 ? "…" : compact(node.getNamedChild(0));
            case "subscript_expression" -> compact(field(node, "object")) + "[]";
            default -> "…";
        };
    }
}

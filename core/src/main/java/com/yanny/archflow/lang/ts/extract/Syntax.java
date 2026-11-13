package com.yanny.archflow.lang.ts.extract;

import com.yanny.archflow.lang.ts.facts.Param;
import com.yanny.archflow.lang.ts.facts.TypeRef;
import org.treesitter.TSNode;
import org.treesitter.TSQueryCapture;
import org.treesitter.TSQueryCursor;
import org.treesitter.TSQueryMatch;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

final class Syntax {
    static final class Syn {
        final String kind;
        final TSNode node;
        final int start;
        final int end;
        final int line;
        final int endLine;
        final List<Syn> children = new ArrayList<>();

        Syn(String kind, TSNode node, Syntax syntax) {
            this.kind = kind;
            this.node = node;
            start = node.getStartByte();
            end = node.getEndByte();
            line = syntax.lineAt(start);
            endLine = syntax.lineAt(Math.max(start, end - 1));
        }

        List<Syn> within(TSNode range) {
            if (range == null) {
                return List.of();
            }
            int from = range.getStartByte();
            int to = range.getEndByte();
            return children.stream().filter(child -> child.start >= from && child.end <= to).toList();
        }

        List<Syn> outside(TSNode range) {
            if (range == null) {
                return children;
            }
            int from = range.getStartByte();
            int to = range.getEndByte();
            return children.stream().filter(child -> child.start < from || child.end > to).toList();
        }

        Syn at(TSNode node) {
            if (node == null) {
                return null;
            }
            int from = node.getStartByte();
            return children.stream().filter(child -> child.start == from).findFirst().orElse(null);
        }

        boolean contains(String kind) {
            return children.stream().anyMatch(child -> child.kind.equals(kind) || child.contains(kind));
        }
    }

    private final byte[] source;
    private final Grammar grammar;
    private final int[] lineStarts;
    final Syn root;

    Syntax(byte[] source, TSNode rootNode, Grammar grammar) {
        this.source = source;
        this.grammar = grammar;
        lineStarts = lineStarts(source);
        List<Syn> captured = new ArrayList<>();
        try (TSQueryCursor cursor = new TSQueryCursor()) {
            cursor.exec(grammar.query, rootNode);
            TSQueryMatch match = new TSQueryMatch();
            while (cursor.nextMatch(match)) {
                for (TSQueryCapture capture : match.getCaptures()) {
                    captured.add(new Syn(grammar.captures[capture.getIndex()], capture.getNode(), this));
                }
            }
        }
        captured.sort(Comparator.<Syn>comparingInt(syn -> syn.start).thenComparingInt(syn -> -syn.end));
        root = new Syn("program", rootNode, this);
        Deque<Syn> open = new ArrayDeque<>();
        open.push(root);
        for (Syn syn : captured) {
            while (open.size() > 1 && syn.end > open.peek().end) {
                open.pop();
            }
            open.peek().children.add(syn);
            open.push(syn);
        }
    }

    String text(TSNode node) {
        return text(node.getStartByte(), node.getEndByte());
    }

    String text(int start, int end) {
        return new String(source, start, end - start, StandardCharsets.UTF_8);
    }

    String collapsed(TSNode node) {
        return collapse(text(node));
    }

    String collapsed(int start, int end) {
        return collapse(text(start, end));
    }

    static String collapse(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    String unparenthesized(TSNode node) {
        if (node.getType().equals("parenthesized_expression") && node.getNamedChildCount() == 1) {
            return collapsed(node.getNamedChild(0));
        }
        return collapsed(node);
    }

    String string(TSNode node) {
        String text = text(node);
        return text.length() >= 2 ? text.substring(1, text.length() - 1) : text;
    }

    private static int[] lineStarts(byte[] source) {
        int[] starts = new int[16];
        int count = 1;
        for (int i = 0; i < source.length; i++) {
            if (source[i] == '\n') {
                if (count == starts.length) {
                    starts = Arrays.copyOf(starts, count * 2);
                }
                starts[count++] = i + 1;
            }
        }
        return Arrays.copyOf(starts, count);
    }

    int lineAt(int offset) {
        int found = Arrays.binarySearch(lineStarts, offset);
        return found >= 0 ? found + 1 : -found - 1;
    }

    int line(TSNode node) {
        return lineAt(node.getStartByte());
    }

    TSNode parameters(TSNode node) {
        TSNode params = field(node, "parameters");
        return params != null ? params : field(node, "parameter");
    }

    TSNode field(TSNode node, String name) {
        TSNode child = node == null ? null : node.getChildByFieldId(grammar.field(name));
        return child == null || child.isNull() ? null : child;
    }

    static List<TSNode> named(TSNode node) {
        List<TSNode> children = new ArrayList<>();
        for (int i = 0; i < node.getNamedChildCount(); i++) {
            children.add(node.getNamedChild(i));
        }
        return children;
    }

    static TSNode named(TSNode node, String type) {
        for (int i = 0; i < node.getNamedChildCount(); i++) {
            TSNode child = node.getNamedChild(i);
            if (child.getType().equals(type)) {
                return child;
            }
        }
        return null;
    }

    static boolean hasToken(TSNode node, String type, int before) {
        for (int i = 0; i < node.getChildCount(); i++) {
            TSNode child = node.getChild(i);
            if (child.getStartByte() >= before) {
                return false;
            }
            if (child.getType().equals(type)) {
                return true;
            }
        }
        return false;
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

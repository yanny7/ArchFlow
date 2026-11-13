package com.yanny.archflow.lang.ada.extract;

import com.yanny.archflow.lang.ada.facts.SubprogramFacts.Param;
import com.yanny.archflow.lang.treesitter.CaptureTree;
import com.yanny.archflow.lang.treesitter.Grammar;
import org.treesitter.TSNode;

import java.util.ArrayList;
import java.util.List;

final class AdaSyntax extends CaptureTree {
    AdaSyntax(byte[] source, TSNode rootNode, Grammar grammar) {
        super(source, rootNode, grammar);
    }

    List<String> path(TSNode node) {
        if (node == null) {
            return null;
        }
        return switch (node.getType()) {
            case "identifier", "string_literal", "character_literal" -> new ArrayList<>(List.of(text(node)));
            case "selected_component" -> {
                List<String> prefix = path(field(node, "prefix"));
                TSNode selector = field(node, "selector_name");
                if (prefix == null || selector == null) {
                    yield null;
                }
                prefix.add(text(selector));
                yield prefix;
            }
            default -> null;
        };
    }

    String dotted(TSNode node) {
        List<String> path = path(node);
        return path == null ? null : String.join(".", path);
    }

    String name(TSNode node) {
        TSNode name = field(node, "name");
        if (name != null) {
            return dotted(name);
        }
        TSNode identifier = named(node, "identifier");
        return identifier == null ? null : text(identifier);
    }

    TSNode specification(TSNode node) {
        TSNode procedure = named(node, "procedure_specification");
        return procedure != null ? procedure : named(node, "function_specification");
    }

    String subtype(TSNode node) {
        TSNode mark = field(node, "subtype_mark");
        if (mark == null) {
            TSNode access = named(node, "access_definition");
            mark = access == null ? null : field(access, "subtype_mark");
        }
        return mark == null ? null : dotted(mark);
    }

    String result(TSNode specification) {
        TSNode result = specification == null ? null : named(specification, "result_profile");
        return result == null ? null : subtype(result);
    }

    List<Param> params(TSNode owner) {
        if (owner == null) {
            return List.of();
        }
        TSNode formal = named(owner, "formal_part");
        if (formal == null) {
            formal = field(owner, "parameter_profile");
        }
        if (formal == null) {
            return List.of();
        }
        List<Param> params = new ArrayList<>();
        for (TSNode specification : named(formal)) {
            if (!specification.getType().equals("parameter_specification")) {
                continue;
            }
            List<String> names = new ArrayList<>();
            boolean defaulted = false;
            for (int i = 0; i < specification.getChildCount(); i++) {
                TSNode child = specification.getChild(i);
                if (specification.getFieldNameForChild(i) != null) {
                    continue;
                }
                switch (child.getType()) {
                    case "identifier" -> names.add(text(child));
                    case "expression" -> defaulted = true;
                    default -> {
                    }
                }
            }
            String type = subtype(specification);
            for (String name : names) {
                params.add(new Param(name, type, defaulted));
            }
        }
        return params;
    }

    List<String> objectNames(TSNode declaration) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < declaration.getChildCount(); i++) {
            TSNode child = declaration.getChild(i);
            String field = declaration.getFieldNameForChild(i);
            if (child.getType().equals(":")) {
                break;
            }
            if (child.getType().equals("identifier") && (field == null || field.equals("name"))) {
                names.add(text(child));
            }
        }
        return names;
    }
}

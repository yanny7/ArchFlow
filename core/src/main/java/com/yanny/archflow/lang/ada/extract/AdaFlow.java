package com.yanny.archflow.lang.ada.extract;

import com.yanny.archflow.lang.ada.facts.FlowFact;
import com.yanny.archflow.lang.ada.facts.SubprogramFacts.Param;
import com.yanny.archflow.lang.treesitter.CaptureTree.Syn;
import org.treesitter.TSNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static com.yanny.archflow.lang.treesitter.CaptureTree.named;

final class AdaFlow {
    private static final Pattern NAME = Pattern.compile("[A-Za-z]\\w*(\\.[A-Za-z]\\w*)*");
    private static final Set<String> SKIPPED = Set.of("subprogram", "subprogram_renaming", "package", "package_body", "generic",
            "type", "task", "protected", "task_body", "protected_body", "use", "with", "package_renaming", "stub", "entry",
            "component", "instantiation");

    private record Part(TSNode condition, int start, int end) {
    }

    private final AdaSyntax syntax;
    private final Map<String, String> locals = new HashMap<>();
    private final Set<String> localSubprograms = new HashSet<>();
    private final Map<String, List<String>> localInstances = new HashMap<>();
    private boolean nested;

    private AdaFlow(AdaSyntax syntax) {
        this.syntax = syntax;
    }

    static List<FlowFact> read(AdaSyntax syntax, List<Param> params, List<Syn> items) {
        AdaFlow flow = new AdaFlow(syntax);
        params.forEach(param -> flow.locals.put(key(param.name()), param.type()));
        items.forEach(flow::scan);
        return flow.steps(items);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private void local(String name, String type) {
        locals.putIfAbsent(key(name), type);
    }

    private void scan(Syn syn) {
        TSNode node = syn.node;
        switch (syn.kind) {
            case "object" -> {
                String type = syntax.subtype(node);
                syntax.objectNames(node).forEach(name -> local(name, type));
            }
            case "subprogram_body", "subprogram", "subprogram_renaming" -> {
                TSNode specification = syntax.specification(node);
                String name = specification == null ? null : syntax.name(specification);
                if (name != null) {
                    localSubprograms.add(key(name));
                }
                syntax.params(specification).forEach(param -> local(param.name(), param.type()));
            }
            case "instantiation" -> {
                String name = syntax.name(node);
                TSNode generic = syntax.field(node, "generic_name");
                List<String> path = generic == null ? null
                        : syntax.path(generic.getType().equals("function_call") ? syntax.field(generic, "name") : generic);
                if (name != null && path != null) {
                    localInstances.put(key(name), path);
                }
                return;
            }
            case "loop" -> {
                TSNode scheme = named(node, "iteration_scheme");
                TSNode specification = scheme == null ? null : named(scheme, "loop_parameter_specification");
                if (specification == null && scheme != null) {
                    specification = named(scheme, "iterator_specification");
                }
                TSNode identifier = specification == null ? null : named(specification, "identifier");
                if (identifier != null) {
                    local(syntax.text(identifier), null);
                }
            }
            case "handler" -> {
                TSNode choice = named(node, "choice_parameter_specification");
                TSNode identifier = choice == null ? null : named(choice, "identifier");
                if (identifier != null) {
                    local(syntax.text(identifier), null);
                }
            }
            case "return" -> {
                TSNode declaration = named(node, "extended_return_object_declaration");
                TSNode identifier = declaration == null ? null : named(declaration, "identifier");
                if (identifier != null) {
                    local(syntax.text(identifier), syntax.subtype(declaration));
                }
            }
            case "accept" -> syntax.params(node).forEach(param -> local(param.name(), param.type()));
            case "package", "package_body", "type", "task_body", "protected_body" -> {
                return;
            }
            default -> {
            }
        }
        syn.children.forEach(this::scan);
    }

    private List<FlowFact> steps(List<Syn> items) {
        List<FlowFact> out = new ArrayList<>();
        items.forEach(item -> step(item, out));
        return out;
    }

    private void children(Syn syn, List<FlowFact> out) {
        syn.children.forEach(child -> step(child, out));
    }

    private void step(Syn syn, List<FlowFact> out) {
        if (SKIPPED.contains(syn.kind)) {
            return;
        }
        TSNode node = syn.node;
        switch (syn.kind) {
            case "call" -> {
                children(syn, out);
                call(syn, syntax.field(node, "name"), arguments(node), true, out);
            }
            case "function_call" -> {
                children(syn, out);
                call(syn, syntax.field(node, "name"), arguments(node), false, out);
            }
            case "name" -> {
                children(syn, out);
                name(syn, out);
            }
            case "if" -> ifBranch(syn, out);
            case "case" -> caseBranch(syn, out);
            case "loop" -> {
                TSNode scheme = named(node, "iteration_scheme");
                out.add(new FlowFact.Loop(syn.line, scheme == null ? "loop" : syntax.collapsed(scheme), steps(syn.children)));
            }
            case "handler" -> {
                int arrow = token(node, "=>");
                String header = syntax.collapsed(syn.start, arrow < 0 ? syn.end : arrow);
                out.add(new FlowFact.Branch(syn.line, null, List.of(new FlowFact.Arm(header, steps(syn.children)))));
            }
            case "select" -> selectBranch(syn, out);
            case "return" -> {
                children(syn, out);
                if (!nested) {
                    out.add(new FlowFact.Return(syn.line));
                }
            }
            case "raise" -> {
                children(syn, out);
                TSNode name = syntax.field(node, "name");
                out.add(new FlowFact.Throw(syn.line, name == null ? "raise" : syntax.collapsed(name)));
            }
            case "subprogram_body" -> {
                boolean outer = nested;
                nested = true;
                TSNode specification = syntax.specification(node);
                int after = specification == null ? syn.start : specification.getEndByte();
                syn.children.stream().filter(child -> child.start >= after).forEach(child -> step(child, out));
                nested = outer;
            }
            default -> children(syn, out);
        }
    }

    private static int token(TSNode node, String type) {
        for (int i = 0; i < node.getChildCount(); i++) {
            TSNode child = node.getChild(i);
            if (child.getType().equals(type)) {
                return child.getStartByte();
            }
        }
        return -1;
    }

    private List<String> arguments(TSNode node) {
        TSNode actual = named(node, "actual_parameter_part");
        List<String> types = new ArrayList<>();
        if (actual == null) {
            return types;
        }
        for (TSNode association : named(actual)) {
            String text = syntax.collapsed(association);
            int arrow = text.indexOf("=>");
            String value = (arrow < 0 ? text : text.substring(arrow + 2)).trim();
            types.add(value.matches("[A-Za-z][A-Za-z0-9_]*") ? locals.get(key(value)) : null);
        }
        return types;
    }

    private void call(Syn syn, TSNode callee, List<String> args, boolean certain, List<FlowFact> out) {
        if (callee == null || named(syn.node, "tick") != null) {
            return;
        }
        List<String> path = syntax.path(callee);
        String text = syntax.collapsed(callee);
        if (path == null) {
            if (certain) {
                out.add(new FlowFact.Call(syn.line, List.of(), null, args, text, true));
            }
            return;
        }
        emit(syn, path, text, args, certain, out);
    }

    private void name(Syn syn, List<FlowFact> out) {
        String text = syntax.text(syn.start, syn.end);
        if (NAME.matcher(text).matches()) {
            emit(syn, List.of(text.split("\\.")), text, List.of(), false, out);
        }
    }

    private void emit(Syn syn, List<String> path, String text, List<String> args, boolean certain, List<FlowFact> out) {
        String first = key(path.getFirst());
        if (path.size() == 1 && localSubprograms.contains(first)) {
            return;
        }
        List<String> instance = localInstances.get(first);
        if (instance != null) {
            List<String> resolved = new ArrayList<>(instance);
            resolved.addAll(path.subList(1, path.size()));
            out.add(new FlowFact.Call(syn.line, resolved, null, args, text, certain));
            return;
        }
        if (locals.containsKey(first)) {
            String type = locals.get(first);
            if (path.size() == 1 || type == null) {
                if (certain) {
                    out.add(new FlowFact.Call(syn.line, List.of(), null, args, text, true));
                }
                return;
            }
            out.add(new FlowFact.Call(syn.line, path, type, args, text, certain));
            return;
        }
        out.add(new FlowFact.Call(syn.line, path, null, args, text, certain));
    }

    private void ifBranch(Syn syn, List<FlowFact> out) {
        TSNode node = syn.node;
        List<Part> parts = new ArrayList<>();
        TSNode condition = null;
        int thenStart = -1;
        int thenEnd = -1;
        int elseStart = -1;
        int elseEnd = -1;
        List<TSNode> elsifs = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) {
            TSNode child = node.getChild(i);
            String field = node.getFieldNameForChild(i);
            if ("condition".equals(field) && condition == null) {
                condition = child;
            } else if ("statements".equals(field)) {
                thenStart = thenStart < 0 ? child.getStartByte() : thenStart;
                thenEnd = child.getEndByte();
            } else if ("else_statements".equals(field)) {
                elseStart = elseStart < 0 ? child.getStartByte() : elseStart;
                elseEnd = child.getEndByte();
            } else if (child.getType().equals("elsif_statement_item")) {
                elsifs.add(child);
            }
        }
        if (condition == null) {
            children(syn, out);
            return;
        }
        parts.add(new Part(condition, thenStart, thenEnd));
        for (TSNode elsif : elsifs) {
            TSNode elsifCondition = syntax.field(elsif, "condition");
            parts.add(new Part(elsifCondition, elsifCondition == null ? elsif.getStartByte() : elsifCondition.getEndByte(), elsif.getEndByte()));
        }
        if (elseStart >= 0) {
            parts.add(new Part(null, elseStart, elseEnd));
        }
        steps(syn.within(condition)).forEach(out::add);
        out.add(new FlowFact.Branch(syn.line, null, arms(syn, parts, 0)));
    }

    private List<FlowFact.Arm> arms(Syn syn, List<Part> parts, int from) {
        List<FlowFact.Arm> arms = new ArrayList<>();
        for (int k = from; k < parts.size(); k++) {
            Part part = parts.get(k);
            if (part.condition() == null) {
                arms.add(new FlowFact.Arm(null, steps(range(syn, part.start(), part.end()))));
                break;
            }
            List<Syn> conditionSteps = syn.within(part.condition());
            if (k > from && !conditionSteps.isEmpty()) {
                List<FlowFact> otherwise = steps(conditionSteps);
                otherwise.add(new FlowFact.Branch(syntax.line(part.condition()), null, arms(syn, parts, k)));
                arms.add(new FlowFact.Arm(null, otherwise));
                break;
            }
            arms.add(new FlowFact.Arm(syntax.collapsed(part.condition()),
                    part.start() < 0 ? List.of() : steps(range(syn, part.start(), part.end()))));
        }
        return arms;
    }

    private static List<Syn> range(Syn syn, int start, int end) {
        return syn.children.stream().filter(child -> child.start >= start && child.end <= end).toList();
    }

    private void caseBranch(Syn syn, List<FlowFact> out) {
        TSNode subject = named(syn.node, "expression");
        steps(syn.within(subject)).forEach(out::add);
        List<FlowFact.Arm> arms = new ArrayList<>();
        for (Syn alternative : syn.children) {
            if (!alternative.kind.equals("alternative")) {
                continue;
            }
            TSNode choices = named(alternative.node, "discrete_choice_list");
            String label = choices == null ? null : syntax.collapsed(choices);
            arms.add(new FlowFact.Arm("others".equalsIgnoreCase(label) ? null : label, steps(alternative.outside(choices))));
        }
        out.add(new FlowFact.Branch(syn.line, subject == null ? null : syntax.collapsed(subject), arms));
    }

    private void selectBranch(Syn syn, List<FlowFact> out) {
        List<FlowFact.Arm> arms = new ArrayList<>();
        String guard = null;
        for (TSNode alternative : named(syn.node)) {
            if (alternative.getType().equals("guard")) {
                TSNode condition = syntax.field(alternative, "condition");
                guard = condition == null ? null : "when " + syntax.collapsed(condition);
                continue;
            }
            String condition = guard != null ? guard : header(alternative);
            guard = null;
            arms.add(new FlowFact.Arm(condition, steps(syn.within(alternative))));
        }
        out.add(new FlowFact.Branch(syn.line, "select", arms));
    }

    private String header(TSNode alternative) {
        TSNode first = alternative.getNamedChildCount() == 0 ? alternative : alternative.getNamedChild(0);
        String text = syntax.collapsed(first);
        int end = text.length();
        for (String stop : List.of(";", " do ", " do")) {
            int at = text.indexOf(stop);
            if (at >= 0 && at < end) {
                end = at;
            }
        }
        return text.substring(0, end);
    }
}

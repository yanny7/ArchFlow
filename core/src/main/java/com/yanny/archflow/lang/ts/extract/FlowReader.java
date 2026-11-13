package com.yanny.archflow.lang.ts.extract;

import com.yanny.archflow.lang.treesitter.CaptureTree.Syn;
import com.yanny.archflow.lang.FlowFact;
import com.yanny.archflow.lang.ts.facts.CallFact;
import com.yanny.archflow.lang.ts.facts.FunctionFacts;
import com.yanny.archflow.lang.ts.facts.Param;
import com.yanny.archflow.lang.ts.facts.Receiver;
import com.yanny.archflow.lang.ts.facts.TypeRef;
import org.treesitter.TSNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;


final class FlowReader {
    private final Syntax syntax;
    private final Syn primary;
    private final Map<String, Receiver> locals = new HashMap<>();
    private final Set<String> localFunctions = new HashSet<>();
    private boolean inLambda;

    private FlowReader(Syntax syntax, Syn primary) {
        this.syntax = syntax;
        this.primary = primary;
    }

    static List<FlowFact<CallFact>> read(Syntax syntax, List<Param> params, List<Syn> items, Syn primary) {
        FlowReader reader = new FlowReader(syntax, primary);
        params.forEach(reader::declare);
        items.forEach(reader::scan);
        List<FlowFact<CallFact>> out = new ArrayList<>();
        items.forEach(item -> reader.step(item, out));
        return out;
    }

    static Receiver receiver(Syntax syntax, TSNode expression) {
        return new FlowReader(syntax, null).receiver(expression);
    }

    private void declare(Param param) {
        locals.put(param.name(), param.type() == null ? new Receiver.Unknown() : new Receiver.Typed(param.type()));
    }

    private void scan(Syn syn) {
        switch (syn.kind) {
            case "variable" -> {
                TSNode name = syntax.field(syn.node, "name");
                syntax.names(name, local -> locals.putIfAbsent(local, new Receiver.Unknown()));
                TSNode value = syntax.field(syn.node, "value");
                Syn lambda = syn.at(value);
                if (name != null && name.getType().equals("identifier") && lambda != null && lambda.kind.equals("lambda")
                        && lambda.start == value.getStartByte() && lambda.end == value.getEndByte()) {
                    localFunctions.add(syntax.text(name));
                }
            }
            case "function" -> {
                TSNode name = syntax.field(syn.node, "name");
                if (name != null) {
                    localFunctions.add(syntax.text(name));
                }
                scanParams(syn);
            }
            case "lambda", "method" -> scanParams(syn);
            case "for_in" -> syntax.names(syntax.field(syn.node, "left"), local -> locals.putIfAbsent(local, new Receiver.Unknown()));
            case "catch" -> syntax.names(syntax.field(syn.node, "parameter"), local -> locals.putIfAbsent(local, new Receiver.Unknown()));
            case "class" -> {
                TSNode name = syntax.field(syn.node, "name");
                if (name != null) {
                    locals.putIfAbsent(syntax.text(name), new Receiver.Unknown());
                }
                return;
            }
            default -> {
            }
        }
        syn.children.forEach(this::scan);
    }

    private void scanParams(Syn syn) {
        TSNode params = syntax.parameters(syn.node);
        if (params == null) {
            return;
        }
        if (params.getType().equals("identifier")) {
            locals.putIfAbsent(syntax.text(params), new Receiver.Unknown());
            return;
        }
        for (TSNode param : Syntax.named(params)) {
            syntax.names(syntax.field(param, "pattern"), local -> locals.putIfAbsent(local, new Receiver.Unknown()));
        }
    }

    private List<FlowFact<CallFact>> steps(List<Syn> items) {
        List<FlowFact<CallFact>> out = new ArrayList<>();
        items.forEach(item -> step(item, out));
        return out;
    }

    private void children(Syn syn, List<FlowFact<CallFact>> out) {
        syn.children.forEach(child -> step(child, out));
    }

    private void step(Syn syn, List<FlowFact<CallFact>> out) {
        switch (syn.kind) {
            case "call" -> call(syn, out);
            case "new" -> {
                children(syn, out);
                TypeRef type = syntax.expressionRef(syntax.field(syn.node, "constructor"), syntax.field(syn.node, "type_arguments"));
                Receiver receiver = type == null ? new Receiver.Unknown() : new Receiver.Typed(type);
                out.add(new FlowFact.Call<>(syn.line, new CallFact(receiver, FunctionFacts.CONSTRUCTOR, syntax.compact(syn.node), false)));
            }
            case "element" -> {
                children(syn, out);
                element(syn, out);
            }
            case "if" -> ifChain(syn, out);
            case "switch" -> switchBranch(syn, out);
            case "for" -> {
                TSNode init = syntax.field(syn.node, "initializer");
                steps(syn.within(init)).forEach(out::add);
                TSNode body = syntax.field(syn.node, "body");
                out.add(new FlowFact.Loop<>(syn.line, header(syn, body), steps(syn.outside(init))));
            }
            case "for_in" -> {
                TSNode right = syntax.field(syn.node, "right");
                steps(syn.within(right)).forEach(out::add);
                TSNode left = syntax.field(syn.node, "left");
                TSNode operator = syntax.field(syn.node, "operator");
                if (left != null && left.getType().equals("identifier") && right != null && operator != null
                        && syntax.text(operator).equals("of")) {
                    locals.put(syntax.text(left), new Receiver.Element(receiver(right)));
                }
                out.add(new FlowFact.Loop<>(syn.line, header(syn, syntax.field(syn.node, "body")), steps(syn.outside(right))));
            }
            case "while" -> out.add(new FlowFact.Loop<>(syn.line,
                    "while " + syntax.collapsed(syntax.field(syn.node, "condition")), steps(syn.children)));
            case "do" -> out.add(new FlowFact.Loop<>(syn.line,
                    "do while " + syntax.collapsed(syntax.field(syn.node, "condition")), steps(syn.children)));
            case "catch" -> out.add(new FlowFact.Branch<>(syn.line, null,
                    List.of(new FlowFact.Arm<>(header(syn, syntax.field(syn.node, "body")), steps(syn.children)))));
            case "return" -> {
                children(syn, out);
                if (!inLambda) {
                    out.add(new FlowFact.Return<>(syn.line));
                }
            }
            case "throw" -> {
                TSNode thrown = syn.node.getNamedChildCount() == 0 ? null : syn.node.getNamedChild(0);
                Syn creation = thrown != null && thrown.getType().equals("new_expression") ? syn.at(thrown) : null;
                if (creation != null) {
                    syn.children.stream().filter(child -> child != creation).forEach(child -> step(child, out));
                    children(creation, out);
                } else {
                    children(syn, out);
                }
                out.add(new FlowFact.Throw<>(syn.line, syntax.compact(thrown)));
            }
            case "ternary" -> {
                TSNode condition = syntax.field(syn.node, "condition");
                steps(syn.within(condition)).forEach(out::add);
                List<FlowFact<CallFact>> then = steps(syn.within(syntax.field(syn.node, "consequence")));
                List<FlowFact<CallFact>> otherwise = steps(syn.within(syntax.field(syn.node, "alternative")));
                if (!then.isEmpty() || !otherwise.isEmpty()) {
                    out.add(new FlowFact.Branch<>(syn.line, null, List.of(
                            new FlowFact.Arm<>(syntax.collapsed(condition), then), new FlowFact.Arm<>(null, otherwise))));
                }
            }
            case "variable" -> {
                children(syn, out);
                TSNode name = syntax.field(syn.node, "name");
                if (name != null && name.getType().equals("identifier")) {
                    TSNode type = syntax.field(syn.node, "type");
                    TSNode value = syntax.field(syn.node, "value");
                    TypeRef declared = syntax.ref(type);
                    locals.put(syntax.text(name), declared != null ? new Receiver.Typed(declared)
                            : value != null ? receiver(value) : new Receiver.Unknown());
                }
            }
            case "lambda", "function", "method" -> lambda(syn, out);
            case "class", "interface", "alias", "enum", "property", "method_signature", "signature", "namespace", "import",
                 "export", "field", "static_block" -> {
            }
            default -> children(syn, out);
        }
    }

    private void lambda(Syn syn, List<FlowFact<CallFact>> out) {
        if (syn == primary) {
            children(syn, out);
            return;
        }
        syntax.params(syntax.parameters(syn.node)).forEach(this::declare);
        boolean outer = inLambda;
        inLambda = true;
        children(syn, out);
        inLambda = outer;
    }

    private String header(Syn syn, TSNode body) {
        return syntax.collapsed(syn.start, body == null ? syn.end : body.getStartByte());
    }

    private void call(Syn syn, List<FlowFact<CallFact>> out) {
        children(syn, out);
        TSNode function = syntax.field(syn.node, "function");
        if (function == null) {
            return;
        }
        String text = syntax.compact(syn.node);
        switch (function.getType()) {
            case "identifier" -> {
                String name = syntax.text(function);
                if (!localFunctions.contains(name)) {
                    out.add(new FlowFact.Call<>(syn.line, new CallFact(implicit(name), name, text, false)));
                }
            }
            case "member_expression" -> out.add(new FlowFact.Call<>(syn.line, new CallFact(receiver(syntax.field(function, "object")),
                    syntax.text(syntax.field(function, "property")), text, false)));
            case "super" -> out.add(new FlowFact.Call<>(syn.line, new CallFact(new Receiver.Super(), FunctionFacts.CONSTRUCTOR, text, false)));
            case "import" -> {
            }
            default -> out.add(new FlowFact.Call<>(syn.line, new CallFact(new Receiver.Unknown(), "…", text, false)));
        }
    }

    private void element(Syn syn, List<FlowFact<CallFact>> out) {
        TSNode name = syntax.field(syn.node, "name");
        if (name == null) {
            return;
        }
        String text = "<" + syntax.collapsed(name) + ">";
        switch (name.getType()) {
            case "identifier" -> {
                String component = syntax.text(name);
                if (Character.isUpperCase(component.charAt(0)) && !localFunctions.contains(component)) {
                    out.add(new FlowFact.Call<>(syn.line, new CallFact(implicit(component), component, text, true)));
                }
            }
            case "member_expression" -> out.add(new FlowFact.Call<>(syn.line, new CallFact(receiver(syntax.field(name, "object")),
                    syntax.text(syntax.field(name, "property")), text, true)));
            default -> {
            }
        }
    }

    private Receiver implicit(String name) {
        return locals.containsKey(name) ? new Receiver.Unknown() : new Receiver.Implicit();
    }

    private void ifChain(Syn syn, List<FlowFact<CallFact>> out) {
        TSNode condition = syntax.field(syn.node, "condition");
        steps(syn.within(condition)).forEach(out::add);
        List<FlowFact.Arm<CallFact>> arms = new ArrayList<>();
        Syn current = syn;
        while (true) {
            TSNode currentCondition = syntax.field(current.node, "condition");
            arms.add(new FlowFact.Arm<>(syntax.unparenthesized(currentCondition), steps(current.within(syntax.field(current.node, "consequence")))));
            TSNode alternative = syntax.field(current.node, "alternative");
            if (alternative == null) {
                break;
            }
            TSNode statement = alternative.getNamedChildCount() == 0 ? null : alternative.getNamedChild(0);
            Syn next = statement != null && statement.getType().equals("if_statement") ? current.at(statement) : null;
            if (next != null && next.kind.equals("if") && next.within(syntax.field(next.node, "condition")).isEmpty()) {
                current = next;
                continue;
            }
            arms.add(new FlowFact.Arm<>(null, steps(current.within(alternative))));
            break;
        }
        out.add(new FlowFact.Branch<>(syn.line, null, arms));
    }

    private void switchBranch(Syn syn, List<FlowFact<CallFact>> out) {
        TSNode value = syntax.field(syn.node, "value");
        steps(syn.within(value)).forEach(out::add);
        List<FlowFact.Arm<CallFact>> arms = new ArrayList<>();
        for (Syn entry : syn.children) {
            if (entry.kind.equals("case")) {
                TSNode label = syntax.field(entry.node, "value");
                arms.add(new FlowFact.Arm<>(label == null ? null : syntax.collapsed(label), steps(entry.outside(label))));
            }
        }
        out.add(new FlowFact.Branch<>(syn.line, value == null ? null : syntax.unparenthesized(value), arms));
    }

    private Receiver receiver(TSNode expression) {
        if (expression == null) {
            return new Receiver.Unknown();
        }
        return switch (expression.getType()) {
            case "identifier" -> {
                String name = syntax.text(expression);
                yield locals.getOrDefault(name, new Receiver.Name(name));
            }
            case "this" -> new Receiver.This();
            case "super" -> new Receiver.Super();
            case "member_expression" -> new Receiver.Field(receiver(syntax.field(expression, "object")),
                    syntax.text(syntax.field(expression, "property")));
            case "call_expression" -> {
                TSNode function = syntax.field(expression, "function");
                if (function != null && function.getType().equals("identifier")) {
                    String name = syntax.text(function);
                    yield locals.containsKey(name) ? new Receiver.Unknown() : new Receiver.Result(new Receiver.Implicit(), name);
                }
                if (function != null && function.getType().equals("member_expression")) {
                    yield new Receiver.Result(receiver(syntax.field(function, "object")), syntax.text(syntax.field(function, "property")));
                }
                yield new Receiver.Unknown();
            }
            case "new_expression" -> {
                TypeRef type = syntax.expressionRef(syntax.field(expression, "constructor"), syntax.field(expression, "type_arguments"));
                yield type == null ? new Receiver.Unknown() : new Receiver.Typed(type);
            }
            case "as_expression", "type_assertion" -> {
                TypeRef type = expression.getNamedChildCount() < 2 ? null
                        : syntax.ref(expression.getNamedChild(expression.getType().equals("as_expression") ? 1 : 0));
                yield type == null ? new Receiver.Unknown() : new Receiver.Typed(type);
            }
            case "parenthesized_expression", "non_null_expression", "satisfies_expression" ->
                    expression.getNamedChildCount() == 0 ? new Receiver.Unknown() : receiver(expression.getNamedChild(0));
            case "await_expression" -> expression.getNamedChildCount() == 0 ? new Receiver.Unknown()
                    : new Receiver.Awaited(receiver(expression.getNamedChild(0)));
            case "subscript_expression" -> new Receiver.Element(receiver(syntax.field(expression, "object")));
            default -> new Receiver.Unknown();
        };
    }
}

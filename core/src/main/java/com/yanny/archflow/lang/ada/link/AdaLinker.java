package com.yanny.archflow.lang.ada.link;

import com.yanny.archflow.lang.ModelBuilder;
import com.yanny.archflow.lang.ada.facts.AdaFacts;
import com.yanny.archflow.lang.ada.facts.FlowFact;
import com.yanny.archflow.lang.ada.facts.InstanceFacts;
import com.yanny.archflow.lang.ada.facts.RenamingFacts;
import com.yanny.archflow.lang.ada.facts.SubprogramFacts;
import com.yanny.archflow.lang.ada.facts.SubprogramFacts.Param;
import com.yanny.archflow.lang.ada.facts.TypeFacts;
import com.yanny.archflow.lang.ada.link.AdaIndex.Region;
import com.yanny.archflow.lang.ada.link.AdaIndex.Sub;
import com.yanny.archflow.lang.ada.link.AdaIndex.Symbol;
import com.yanny.archflow.lang.ada.link.AdaIndex.TypeInfo;
import com.yanny.archflow.lang.ada.link.AdaIndex.With;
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
import java.util.List;
import java.util.Objects;

public final class AdaLinker {
    private record Target(String id, boolean external, boolean dropped) {
        static final Target UNKNOWN = new Target(null, false, false);
        static final Target EXTERNAL = new Target(null, true, false);
        static final Target DROPPED = new Target(null, false, true);
    }

    private final AdaIndex index;
    private final ModelBuilder model = new ModelBuilder();

    private AdaLinker(AdaIndex index) {
        this.index = index;
    }

    public static Model link(List<AdaFacts> facts) {
        AdaLinker linker = new AdaLinker(new AdaIndex(facts));
        linker.index.regions().forEach(linker::region);
        return linker.model.build();
    }

    private static boolean node(Region region) {
        return region != null && region.location != null && region.instance == null && region.renaming == null;
    }

    private void region(Region region) {
        if (!node(region)) {
            return;
        }
        model.node(new Node(region.id, NodeKind.MODULE, region.name, node(region.parent) ? region.parent.id : null, region.location));
        for (With with : region.withs) {
            Region withed = index.unitRegion(with.name());
            String target = withed == null ? null : container(withed);
            if (target != null) {
                depend(region.id, target, SiteKind.WITH, with.file(), with.line(), with.name());
            }
        }
        for (InstanceFacts instance : region.instances.values()) {
            String target = owner(index.path(region, AdaIndex.parts(instance.generic()), true));
            if (target != null) {
                depend(region.id, target, SiteKind.INSTANTIATION, file(region, instance.name()), instance.line(),
                        instance.name() + " is new " + instance.generic());
            }
        }
        for (RenamingFacts renaming : region.renamings.values()) {
            String target = owner(index.path(region, AdaIndex.parts(renaming.renamed()), true));
            if (target != null) {
                depend(region.id, target, SiteKind.RENAMES, file(region, renaming.name()), renaming.line(),
                        renaming.name() + " renames " + renaming.renamed());
            }
        }
        for (TypeInfo type : region.types.values()) {
            if (type.node()) {
                type(type);
            }
        }
        for (List<Sub> overloads : region.subprograms.values()) {
            for (Sub sub : overloads) {
                if (sub.owner == null || !sub.owner.node()) {
                    sub(sub);
                }
            }
        }
        if (!region.init.isEmpty()) {
            String id = region.id + "#" + SubprogramFacts.ELABORATION + "()";
            Location location = region.initLocation;
            if (model.node(new Node(id, NodeKind.METHOD, "elaboration", region.id, location))) {
                model.flow(id, steps(region.init, region, region.id, id, location.file()));
            }
        }
    }

    private static String file(Region region, String name) {
        return region.declarationFiles.getOrDefault(AdaIndex.key(name), region.file());
    }

    private String owner(Symbol symbol) {
        return switch (symbol) {
            case Symbol.Package(Region region) -> container(region);
            case Symbol.Subs(List<Sub> subs, TypeInfo ignored) -> subs.isEmpty() ? null : subs.getFirst().container();
            case Symbol.Type(TypeInfo type) -> container(type);
            case null, default -> null;
        };
    }

    private static String container(Region region) {
        for (Region current = region; current != null; current = current.parent) {
            if (node(current)) {
                return current.id;
            }
        }
        return null;
    }

    private static String container(TypeInfo type) {
        return type.node() ? type.id : container(type.region);
    }

    private void type(TypeInfo type) {
        model.node(new Node(type.id, NodeKind.TYPE, type.facts.name(), type.region.id, type.facts.location()));
        String file = type.facts.location().file();
        List<String> supertypes = new ArrayList<>();
        if (type.facts.parent() != null) {
            supertypes.add(type.facts.parent());
        }
        supertypes.addAll(type.facts.progenitors());
        for (String name : supertypes) {
            TypeInfo supertype = index.type(type.region, name);
            if (supertype != null) {
                depend(type.id, container(supertype), SiteKind.SUPERTYPE, file, type.facts.location().line(), name);
            }
        }
        for (TypeFacts.Component component : type.facts.components()) {
            TypeInfo componentType = index.type(type.region, component.type());
            if (componentType != null) {
                depend(type.id, container(componentType), SiteKind.FIELD, file, component.line(), component.name());
            }
        }
        for (Sub sub : type.operations) {
            if (sub(sub) && (type.facts.kind() == TypeFacts.Kind.TAGGED || type.facts.kind() == TypeFacts.Kind.INTERFACE)) {
                overrides(type, sub);
            }
        }
    }

    private void overrides(TypeInfo type, Sub sub) {
        String name = AdaIndex.key(sub.facts().name());
        int params = sub.params().size();
        index.hierarchy(type, current -> {
            if (current != type) {
                current.operations.stream()
                        .filter(other -> AdaIndex.key(other.facts().name()).equals(name) && other.params().size() == params)
                        .findFirst()
                        .ifPresent(other -> model.edge(new Edge(EdgeKind.OVERRIDE, sub.id(), other.id())));
            }
            return null;
        });
    }

    private boolean sub(Sub sub) {
        String id = sub.id();
        String container = sub.container();
        SubprogramFacts facts = sub.facts();
        String signature = id.substring(id.indexOf('#') + 1);
        Location location = sub.location();
        for (Param param : facts.params()) {
            dependOnType(container, sub.region, param.type(), SiteKind.PARAMETER, location, param.name() + " of " + signature);
        }
        dependOnType(container, sub.region, facts.result(), SiteKind.RETURN, location, "of " + signature);
        String name = facts.name().equals(SubprogramFacts.TASK_BODY) ? "task body" : facts.name();
        if (!model.node(new Node(id, NodeKind.METHOD, name, container, location))) {
            return false;
        }
        List<FlowFact> flow = sub.body != null ? sub.body.flow() : List.of();
        if (facts.renames() != null) {
            flow = List.of(new FlowFact.Call(location.line(), AdaIndex.parts(facts.renames()), null, facts.params().stream().map(Param::type).toList(),
                    facts.renames(), true));
        }
        if (!flow.isEmpty()) {
            model.flow(id, steps(flow, sub.region, container, id, location.file()));
        }
        return true;
    }

    private void dependOnType(String from, Region region, String typeName, SiteKind kind, Location location, String text) {
        TypeInfo type = index.type(region, typeName);
        if (type != null) {
            String to = container(type);
            if (to != null) {
                depend(from, to, kind, location.file(), location.line(), text);
            }
        }
    }

    private void depend(String from, String to, SiteKind kind, String file, int line, String text) {
        if (to == null || to.equals(from) || from.startsWith(to + ".") || to.startsWith(from + ".")) {
            return;
        }
        Edge edge = new Edge(EdgeKind.DEPENDENCY, from, to);
        model.edge(edge);
        model.site(new Site(edge, kind, file, line, text));
    }

    private List<Step> steps(List<FlowFact> facts, Region region, String container, String method, String file) {
        return facts.stream()
                .map(fact -> step(fact, region, container, method, file))
                .filter(Objects::nonNull)
                .toList();
    }

    private Step step(FlowFact fact, Region region, String container, String method, String file) {
        return switch (fact) {
            case FlowFact.Call call -> {
                Target target = target(call, region);
                if (target.dropped()) {
                    yield null;
                }
                if (target.id() != null) {
                    model.edge(new Edge(EdgeKind.CALL, method, target.id()));
                    depend(container, target.id().substring(0, target.id().indexOf('#')), SiteKind.CALL, file, call.line(), call.text());
                }
                yield new Step.Call(call.line(), target.id(), call.text(), target.external());
            }
            case FlowFact.Branch branch -> new Step.Branch(branch.line(), branch.subject(), branch.arms().stream()
                    .map(arm -> new Step.Arm(arm.condition(), steps(arm.facts(), region, container, method, file)))
                    .toList());
            case FlowFact.Loop loop -> new Step.Loop(loop.line(), loop.header(), steps(loop.facts(), region, container, method, file));
            case FlowFact.Return ret -> new Step.Return(ret.line());
            case FlowFact.Throw thrown -> new Step.Throw(thrown.line(), thrown.text());
        };
    }

    private Target target(FlowFact.Call call, Region region) {
        if (call.path().isEmpty()) {
            return Target.UNKNOWN;
        }
        Symbol symbol;
        if (call.receiverType() != null) {
            TypeInfo type = index.type(region, call.receiverType());
            if (type == null) {
                return call.certain() ? Target.EXTERNAL : Target.DROPPED;
            }
            symbol = new Symbol.Value(type);
            for (int i = 1; i < call.path().size() && symbol != null; i++) {
                symbol = index.member(symbol, call.path().get(i));
            }
        } else {
            symbol = index.path(region, call.path(), true);
        }
        return switch (symbol) {
            case Symbol.Subs(List<Sub> subs, TypeInfo self) -> {
                List<String> types = new ArrayList<>();
                if (self != null) {
                    types.add(self.facts.name());
                }
                types.addAll(call.argTypes());
                Sub chosen = choose(subs, types, call.certain());
                yield chosen == null ? Target.DROPPED : new Target(chosen.id(), false, false);
            }
            case Symbol.External ignored -> call.certain() ? Target.EXTERNAL : Target.DROPPED;
            case null -> call.certain() ? Target.EXTERNAL : Target.DROPPED;
            default -> call.certain() ? Target.UNKNOWN : Target.DROPPED;
        };
    }

    private static Sub choose(List<Sub> subs, List<String> types, boolean certain) {
        int args = types.size();
        Sub best = null;
        int bestScore = -1;
        for (Sub sub : subs) {
            if (!(certain || sub.function()) || sub.required() > args || args > sub.params().size()) {
                continue;
            }
            int score = 0;
            for (int i = 0; i < args; i++) {
                if (types.get(i) != null && sameType(types.get(i), sub.params().get(i).type())) {
                    score++;
                }
            }
            if (score > bestScore) {
                best = sub;
                bestScore = score;
            }
        }
        return best != null ? best : certain && !subs.isEmpty() ? subs.getFirst() : null;
    }

    private static boolean sameType(String argument, String parameter) {
        return parameter != null && simple(argument).equalsIgnoreCase(simple(parameter));
    }

    private static String simple(String type) {
        return type.substring(type.lastIndexOf('.') + 1);
    }
}

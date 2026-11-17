package com.yanny.archflow.lang.ts.link;

import com.yanny.archflow.lang.ts.facts.FieldFacts;
import com.yanny.archflow.lang.ts.facts.CallFact;
import com.yanny.archflow.lang.ts.facts.FunctionFacts;
import com.yanny.archflow.lang.ts.facts.Receiver;
import com.yanny.archflow.lang.ts.facts.TypeRef;
import com.yanny.archflow.lang.ts.link.TsIndex.MethodHit;
import com.yanny.archflow.lang.ts.link.TsIndex.Scope;
import com.yanny.archflow.lang.ts.link.TsIndex.Symbol;
import com.yanny.archflow.lang.ts.link.TsIndex.TypeInfo;

import java.util.Set;

final class CallResolver {
    private static final int DEPTH = 8;
    private static final Set<String> ELEMENTS = Set.of(TypeRef.ARRAY, "ReadonlyArray", "Set", "ReadonlySet", "Iterable");

    record Context(Scope scope, TypeInfo type) {
    }

    record Target(String id, boolean external) {
        static final Target UNKNOWN = new Target(null, false);
        static final Target EXTERNAL = new Target(null, true);
    }

    private record Held(Symbol symbol, TypeRef ref, Scope scope) {
        static final Held EXTERNAL = new Held(TsIndex.EXTERNAL, null, null);
    }

    private final TsIndex index;

    CallResolver(TsIndex index) {
        this.index = index;
    }

    Target target(CallFact call, Context context) {
        if (call.name().equals(FunctionFacts.CONSTRUCTOR)) {
            return constructor(call, context);
        }
        if (call.receiver() instanceof Receiver.Implicit) {
            return target(index.value(context.scope(), call.name()), call.element());
        }
        Held owner = held(call.receiver(), context, 0);
        if (owner == null) {
            return Target.UNKNOWN;
        }
        return switch (owner.symbol()) {
            case Symbol.Type(TypeInfo type) -> {
                MethodHit hit = index.method(type, call.name());
                yield hit == null ? Target.EXTERNAL : new Target(hit.id(), false);
            }
            case Symbol.Namespace(Scope scope) -> target(index.member(scope, call.name(), true), call.element());
            case Symbol.External ignored -> Target.EXTERNAL;
            default -> Target.UNKNOWN;
        };
    }

    private Target target(Symbol symbol, boolean element) {
        return switch (symbol) {
            case Symbol.Function function -> new Target(function.id(), false);
            case Symbol.Type(TypeInfo type) when element -> {
                MethodHit render = index.method(type, "render");
                yield new Target(render == null ? type.id() : render.id(), false);
            }
            case Symbol.External ignored -> Target.EXTERNAL;
            case null -> Target.EXTERNAL;
            default -> Target.UNKNOWN;
        };
    }

    private Target constructor(CallFact call, Context context) {
        Symbol owner = switch (call.receiver()) {
            case Receiver.Super ignored -> context.type() == null ? null : index.resolve(context.type().facts().superclass(), context.type().scope());
            case Receiver.Typed(TypeRef ref) -> index.resolve(ref, context.scope());
            default -> null;
        };
        if (owner instanceof Symbol.Type(TypeInfo type)) {
            FunctionFacts constructor = type.method(FunctionFacts.CONSTRUCTOR);
            return new Target(constructor == null ? type.id() : type.methodId(constructor), false);
        }
        return call.receiver() instanceof Receiver.Unknown || owner != null && !(owner instanceof Symbol.External)
                ? Target.UNKNOWN : Target.EXTERNAL;
    }

    private Held held(Receiver receiver, Context context, int depth) {
        if (depth > DEPTH) {
            return null;
        }
        return switch (receiver) {
            case Receiver.Implicit ignored -> null;
            case Receiver.Unknown ignored -> null;
            case Receiver.Local ignored -> null;
            case Receiver.This ignored -> context.type() == null ? null : new Held(new Symbol.Type(context.type()), null, null);
            case Receiver.Super ignored -> context.type() == null ? null
                    : typed(context.type().facts().superclass(), context.type().scope());
            case Receiver.Typed(TypeRef ref) -> typed(ref, context.scope());
            case Receiver.Name(String name) -> named(index.value(context.scope(), name), depth);
            case Receiver.Field(Receiver inner, String name) -> field(held(inner, context, depth + 1), name, depth);
            case Receiver.Result(Receiver inner, String method) -> result(inner, method, context, depth);
            case Receiver.Element(Receiver inner) -> {
                Held held = held(inner, context, depth + 1);
                if (held == null || held.ref() == null || !ELEMENTS.contains(held.ref().name()) || held.ref().args().isEmpty()) {
                    yield held != null && held.symbol() instanceof Symbol.External ? Held.EXTERNAL : null;
                }
                yield typed(held.ref().args().getFirst(), held.scope());
            }
            case Receiver.Awaited(Receiver inner) -> {
                Held held = held(inner, context, depth + 1);
                if (held != null && held.ref() != null && "Promise".equals(held.ref().name()) && !held.ref().args().isEmpty()) {
                    yield typed(held.ref().args().getFirst(), held.scope());
                }
                yield held;
            }
        };
    }

    private Held typed(TypeRef ref, Scope scope) {
        if (ref == null) {
            return null;
        }
        if (ref.name() == null) {
            for (TypeRef arg : ref.args()) {
                Held held = typed(arg, scope);
                if (held != null && !(held.symbol() instanceof Symbol.External)) {
                    return held;
                }
            }
            return ref.args().isEmpty() ? null : Held.EXTERNAL;
        }
        Symbol symbol = index.resolve(ref, scope);
        return new Held(symbol == null ? TsIndex.EXTERNAL : symbol, ref, scope);
    }

    private Held named(Symbol symbol, int depth) {
        return switch (symbol) {
            case Symbol.Variable(Scope scope, var variable) -> variable.type() != null ? typed(variable.type(), scope)
                    : held(variable.inferred(), new Context(scope, null), depth + 1);
            case Symbol.Function function -> {
                Scope merged = function.scope().namespaces.get(function.facts().name());
                yield merged == null ? null : new Held(new Symbol.Namespace(merged), null, null);
            }
            case null -> Held.EXTERNAL;
            default -> new Held(symbol, null, null);
        };
    }

    private Held field(Held owner, String name, int depth) {
        if (owner == null) {
            return null;
        }
        return switch (owner.symbol()) {
            case Symbol.Type(TypeInfo type) -> {
                FieldFacts field = index.inHierarchy(type, current -> current.field(name));
                if (field != null) {
                    TypeInfo declaring = index.inHierarchy(type, current -> current.field(name) != null ? current : null);
                    yield typed(field.type(), declaring.scope());
                }
                MethodHit getter = index.method(type, "get " + name);
                if (getter != null) {
                    yield typed(getter.method().returnType(), getter.owner().scope());
                }
                yield index.method(type, name) != null ? null : Held.EXTERNAL;
            }
            case Symbol.Namespace(Scope scope) -> named(index.member(scope, name, true), depth);
            case Symbol.External ignored -> Held.EXTERNAL;
            default -> null;
        };
    }

    private Held result(Receiver inner, String method, Context context, int depth) {
        if (inner instanceof Receiver.Implicit) {
            return returned(index.value(context.scope(), method));
        }
        Held owner = held(inner, context, depth + 1);
        if (owner == null) {
            return null;
        }
        return switch (owner.symbol()) {
            case Symbol.Type(TypeInfo type) -> {
                MethodHit hit = index.method(type, method);
                yield hit == null ? Held.EXTERNAL : typed(hit.method().returnType(), hit.owner().scope());
            }
            case Symbol.Namespace(Scope scope) -> returned(index.member(scope, method, true));
            case Symbol.External ignored -> Held.EXTERNAL;
            default -> null;
        };
    }

    private Held returned(Symbol symbol) {
        return switch (symbol) {
            case Symbol.Function function -> typed(function.facts().returnType(), function.scope());
            case Symbol.External ignored -> Held.EXTERNAL;
            case null -> Held.EXTERNAL;
            default -> null;
        };
    }
}

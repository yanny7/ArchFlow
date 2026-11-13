package com.yanny.archflow.lang.ada.link;

import com.yanny.archflow.lang.ada.facts.AdaFacts;
import com.yanny.archflow.lang.ada.facts.Declaration;
import com.yanny.archflow.lang.FlowFact;
import com.yanny.archflow.lang.ada.facts.CallFact;
import com.yanny.archflow.lang.ada.facts.InstanceFacts;
import com.yanny.archflow.lang.ada.facts.ObjectFacts;
import com.yanny.archflow.lang.ada.facts.PackageFacts;
import com.yanny.archflow.lang.ada.facts.RenamingFacts;
import com.yanny.archflow.lang.ada.facts.SubprogramFacts;
import com.yanny.archflow.lang.ada.facts.SubprogramFacts.Param;
import com.yanny.archflow.lang.ada.facts.TypeFacts;
import com.yanny.archflow.lang.ada.facts.UnitFacts;
import com.yanny.archflow.model.Location;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

final class AdaIndex {
    record With(String name, String file, int line) {
    }

    static final class Region {
        final String id;
        final String name;
        Region parent;
        final List<PackageFacts> parts = new ArrayList<>();
        final Map<String, List<Sub>> subprograms = new LinkedHashMap<>();
        final Map<String, TypeInfo> types = new LinkedHashMap<>();
        final Map<String, ObjectFacts> objects = new LinkedHashMap<>();
        final Map<String, Region> packages = new LinkedHashMap<>();
        final Map<String, InstanceFacts> instances = new LinkedHashMap<>();
        final Map<String, RenamingFacts> renamings = new LinkedHashMap<>();
        final List<String> uses = new ArrayList<>();
        final List<With> withs = new ArrayList<>();
        final List<String> files = new ArrayList<>();
        final Map<String, String> declarationFiles = new LinkedHashMap<>();
        final List<FlowFact<CallFact>> init = new ArrayList<>();
        Location location;
        Location initLocation;
        InstanceFacts instance;
        RenamingFacts renaming;

        Region(String id, Region parent) {
            this.id = id;
            this.name = id.substring(id.lastIndexOf('.') + 1);
            this.parent = parent;
        }

        String file() {
            return location != null ? location.file() : files.isEmpty() ? "" : files.getFirst();
        }
    }

    static final class TypeInfo {
        final String id;
        final Region region;
        TypeFacts facts;
        final List<Sub> operations = new ArrayList<>();

        TypeInfo(String id, Region region, TypeFacts facts) {
            this.id = id;
            this.region = region;
            this.facts = facts;
        }

        boolean node() {
            return switch (facts.kind()) {
                case TAGGED, INTERFACE, TASK, PROTECTED -> true;
                default -> false;
            };
        }
    }

    static final class Sub {
        final Region region;
        SubprogramFacts declaration;
        SubprogramFacts body;
        TypeInfo owner;

        Sub(Region region, SubprogramFacts facts) {
            this.region = region;
            if (facts.body()) {
                body = facts;
            } else {
                declaration = facts;
            }
        }

        SubprogramFacts facts() {
            return declaration != null ? declaration : body;
        }

        List<Param> params() {
            return facts().params();
        }

        String container() {
            return owner != null && owner.node() ? owner.id : region.id;
        }

        String id() {
            return container() + "#" + facts().name() + params().stream()
                    .map(param -> param.type() == null ? "?" : param.type().substring(param.type().lastIndexOf('.') + 1))
                    .collect(Collectors.joining(",", "(", ")"));
        }

        Location location() {
            return body != null ? body.location() : declaration.location();
        }

        boolean function() {
            return facts().result() != null;
        }

        int required() {
            return (int) params().stream().filter(param -> !param.defaulted()).count();
        }
    }

    sealed interface Symbol {
        record Subs(List<Sub> subs, TypeInfo self) implements Symbol {
        }

        record Type(TypeInfo type) implements Symbol {
        }

        record Package(Region region) implements Symbol {
        }

        record Value(TypeInfo type) implements Symbol {
        }

        record External() implements Symbol {
        }
    }

    static final Symbol EXTERNAL = new Symbol.External();

    private final Map<String, Region> units = new LinkedHashMap<>();
    private final List<Region> regions = new ArrayList<>();
    private final List<TypeInfo> types = new ArrayList<>();
    private final Set<Object> resolving = new HashSet<>();
    private final Map<String, Optional<Symbol>> lookups = new HashMap<>();
    private final Map<String, Optional<TypeInfo>> typeLookups = new HashMap<>();

    private record Subunit(String parent, Declaration item, String file) {
    }

    AdaIndex(List<AdaFacts> files) {
        List<Subunit> subunits = new ArrayList<>();
        for (AdaFacts facts : files.stream().sorted(Comparator.comparing((AdaFacts facts) -> base(facts.file()))
                .thenComparing(facts -> !facts.file().endsWith(".ads")).thenComparing(AdaFacts::file)).toList()) {
            for (UnitFacts unit : facts.units()) {
                if (unit.separateParent() != null) {
                    subunits.add(new Subunit(unit.separateParent(), unit.item(), facts.file()));
                    continue;
                }
                Region region = unit(unit.item().name());
                if (region == null || unit.item() instanceof PackageFacts pkg
                        && region.parts.stream().anyMatch(part -> part.body() == pkg.body())) {
                    continue;
                }
                region.files.add(facts.file());
                region.uses.addAll(unit.uses());
                unit.withs().forEach(with -> region.withs.add(new With(with.name(), facts.file(), with.line())));
                switch (unit.item()) {
                    case PackageFacts pkg -> part(region, pkg);
                    case SubprogramFacts subprogram -> {
                        if (region.location == null || subprogram.body()) {
                            region.location = subprogram.location();
                        }
                        subprogram(region, subprogram);
                    }
                    case InstanceFacts instance -> region.instance = instance;
                    case RenamingFacts renaming -> region.renaming = renaming;
                    default -> {
                    }
                }
            }
        }
        for (Subunit subunit : subunits) {
            Region parent = find(subunit.parent());
            if (parent == null) {
                continue;
            }
            switch (subunit.item()) {
                case SubprogramFacts subprogram -> subprogram(parent, subprogram);
                case PackageFacts pkg -> part(nested(parent, pkg.name()), pkg);
                case TypeFacts type -> type(parent, type);
                default -> {
                }
            }
        }
        for (Region region : List.copyOf(units.values())) {
            int dot = region.id.lastIndexOf('.');
            if (region.parent == null && dot > 0) {
                region.parent = units.get(key(region.id.substring(0, dot)));
            }
        }
        for (Region region : regions) {
            primitives(region);
        }
    }

    private Region unit(String name) {
        if (name == null || name.equals("?")) {
            return null;
        }
        String key = key(name);
        Region region = units.get(key);
        if (region == null) {
            int dot = name.lastIndexOf('.');
            Region parent = dot < 0 ? null : units.get(key(name.substring(0, dot)));
            region = new Region(name, parent);
            units.put(key, region);
            regions.add(region);
        }
        return region;
    }

    private Region find(String name) {
        Region region = units.get(key(name));
        if (region != null) {
            return region;
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return null;
        }
        Region outer = find(name.substring(0, dot));
        return outer == null ? null : outer.packages.get(key(name.substring(dot + 1)));
    }

    private Region nested(Region outer, String name) {
        return outer.packages.computeIfAbsent(key(name), k -> {
            Region region = new Region(outer.id + "." + name, outer);
            regions.add(region);
            return region;
        });
    }

    private void part(Region region, PackageFacts pkg) {
        region.parts.add(pkg);
        if (region.location == null || pkg.body()) {
            region.location = pkg.location();
        }
        region.uses.addAll(pkg.uses());
        if (!pkg.init().isEmpty()) {
            region.init.addAll(pkg.init());
            region.initLocation = pkg.initLocation();
        }
        for (Declaration declaration : pkg.declarations()) {
            switch (declaration) {
                case PackageFacts inner -> part(nested(region, inner.name()), inner);
                case SubprogramFacts subprogram -> subprogram(region, subprogram);
                case TypeFacts type -> type(region, type);
                case ObjectFacts object -> region.objects.putIfAbsent(key(object.name()), object);
                case InstanceFacts instance -> {
                    region.instances.putIfAbsent(key(instance.name()), instance);
                    region.declarationFiles.putIfAbsent(key(instance.name()), pkg.location().file());
                }
                case RenamingFacts renaming -> {
                    region.renamings.putIfAbsent(key(renaming.name()), renaming);
                    region.declarationFiles.putIfAbsent(key(renaming.name()), pkg.location().file());
                }
            }
        }
    }

    private void subprogram(Region region, SubprogramFacts facts) {
        List<Sub> overloads = region.subprograms.computeIfAbsent(key(facts.name()), k -> new ArrayList<>());
        String profile = profile(facts.params());
        for (Sub sub : overloads) {
            if (profile(sub.params()).equals(profile)) {
                if (facts.body() && sub.body == null) {
                    sub.body = facts;
                } else if (!facts.body() && sub.declaration == null) {
                    sub.declaration = facts;
                }
                return;
            }
        }
        overloads.add(new Sub(region, facts));
    }

    private static String profile(List<Param> params) {
        return params.stream()
                .map(param -> param.type() == null ? "?" : key(param.type().substring(param.type().lastIndexOf('.') + 1)))
                .collect(Collectors.joining(","));
    }

    private void type(Region region, TypeFacts facts) {
        TypeInfo existing = region.types.get(key(facts.name()));
        if (existing == null) {
            TypeInfo type = new TypeInfo(region.id + "." + facts.name(), region, facts);
            region.types.put(key(facts.name()), type);
            types.add(type);
            operations(type, facts);
            return;
        }
        TypeFacts old = existing.facts;
        TypeFacts.Kind kind = old.kind() == TypeFacts.Kind.TAGGED || facts.kind() == TypeFacts.Kind.TAGGED ? TypeFacts.Kind.TAGGED
                : facts.kind() != TypeFacts.Kind.OTHER ? facts.kind() : old.kind();
        List<TypeFacts.Component> components = new ArrayList<>(old.components());
        components.addAll(facts.components());
        List<String> progenitors = new ArrayList<>(old.progenitors());
        facts.progenitors().stream().filter(p -> !progenitors.contains(p)).forEach(progenitors::add);
        Location location = facts.body() || old.location() == null ? old.location() : old.location();
        existing.facts = new TypeFacts(old.name(), kind, old.parent() != null ? old.parent() : facts.parent(), progenitors,
                location, components, List.of(), false);
        operations(existing, facts);
    }

    private void operations(TypeInfo type, TypeFacts facts) {
        for (SubprogramFacts operation : facts.operations()) {
            String profile = profile(operation.params());
            Sub match = type.operations.stream()
                    .filter(sub -> key(sub.facts().name()).equals(key(operation.name())) && profile(sub.params()).equals(profile))
                    .findFirst()
                    .orElse(null);
            if (match == null) {
                Sub sub = new Sub(type.region, operation);
                sub.owner = type;
                type.operations.add(sub);
            } else if (operation.body()) {
                match.body = operation;
            } else {
                match.declaration = operation;
            }
        }
    }

    private void primitives(Region region) {
        for (List<Sub> overloads : region.subprograms.values()) {
            for (Sub sub : overloads) {
                if (sub.params().isEmpty() || sub.params().getFirst().type() == null) {
                    continue;
                }
                String type = sub.params().getFirst().type();
                TypeInfo owner = type.contains(".") ? null : region.types.get(key(type));
                if (owner != null && (owner.facts.kind() == TypeFacts.Kind.TAGGED || owner.facts.kind() == TypeFacts.Kind.INTERFACE)) {
                    sub.owner = owner;
                    owner.operations.add(sub);
                }
            }
        }
    }

    private static String base(String file) {
        int dot = file.lastIndexOf('.');
        return dot < 0 ? file : file.substring(0, dot);
    }

    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    static List<String> parts(String dotted) {
        return List.of(dotted.split("\\."));
    }

    List<Region> regions() {
        return regions;
    }

    List<TypeInfo> types() {
        return types;
    }

    Region unitRegion(String name) {
        return units.get(key(name));
    }

    Symbol lookup(Region from, String name) {
        String key = key(name);
        String cacheKey = from.id + " " + key;
        Optional<Symbol> cached = lookups.get(cacheKey);
        if (cached == null) {
            cached = Optional.ofNullable(uncachedLookup(from, key));
            lookups.put(cacheKey, cached);
        }
        return cached.orElse(null);
    }

    private Symbol uncachedLookup(Region from, String key) {
        Symbol direct = direct(from, key);
        if (direct != null) {
            return direct;
        }
        for (Region region = from; region != null; region = region.parent) {
            for (String used : region.uses) {
                if (path(region, parts(used), false) instanceof Symbol.Package(Region usedRegion)) {
                    Symbol found = local(usedRegion, key, new HashSet<>());
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    private Symbol direct(Region from, String key) {
        for (Region region = from; region != null; region = region.parent) {
            Symbol found = local(region, key, new HashSet<>());
            if (found != null) {
                return found;
            }
        }
        Region unit = units.get(key);
        return unit == null ? null : new Symbol.Package(unit);
    }

    private Symbol local(Region region, String key, Set<String> visiting) {
        if (!visiting.add(region.id + "\n" + key)) {
            return null;
        }
        List<Sub> subs = region.subprograms.get(key);
        if (subs != null) {
            return new Symbol.Subs(subs, null);
        }
        ObjectFacts object = region.objects.get(key);
        if (object != null) {
            TypeInfo type = type(region, object.type());
            return type != null ? new Symbol.Value(type) : object.type() == null ? null : EXTERNAL;
        }
        TypeInfo type = region.types.get(key);
        if (type != null) {
            return new Symbol.Type(type);
        }
        Region pkg = region.packages.get(key);
        if (pkg != null) {
            return new Symbol.Package(pkg);
        }
        InstanceFacts instance = region.instances.get(key);
        if (instance != null) {
            return instance(region, instance);
        }
        RenamingFacts renaming = region.renamings.get(key);
        if (renaming != null) {
            return guarded(renaming, () -> path(region, parts(renaming.renamed()), true));
        }
        Region child = units.get(key(region.id) + "." + key);
        return child == null ? null : alias(new Symbol.Package(child));
    }

    private Symbol instance(Region region, InstanceFacts instance) {
        Symbol generic = guarded(instance, () -> path(region, parts(instance.generic()), true));
        return generic == null ? EXTERNAL : generic;
    }

    private Symbol guarded(Object key, Supplier<Symbol> resolve) {
        if (!resolving.add(key)) {
            return EXTERNAL;
        }
        try {
            return resolve.get();
        } finally {
            resolving.remove(key);
        }
    }

    private Symbol alias(Symbol symbol) {
        if (symbol instanceof Symbol.Package(Region region)) {
            if (region.instance != null) {
                return instance(region, region.instance);
            }
            if (region.renaming != null) {
                return guarded(region.renaming, () -> path(region, parts(region.renaming.renamed()), true));
            }
        }
        return symbol;
    }

    Symbol path(Region from, List<String> path, boolean withUses) {
        String first = key(path.getFirst());
        Symbol symbol = alias(withUses ? lookup(from, first) : direct(from, first));
        for (int i = 1; i < path.size() && symbol != null; i++) {
            symbol = member(symbol, path.get(i));
        }
        if (symbol == null && withs(from).stream().anyMatch(with -> key(with).startsWith(first))) {
            return EXTERNAL;
        }
        return symbol;
    }

    Symbol member(Symbol symbol, String name) {
        String key = key(name);
        return switch (symbol) {
            case Symbol.Package(Region region) -> alias(local(region, key, new HashSet<>()));
            case Symbol.External external -> external;
            case Symbol.Type(TypeInfo type) -> {
                List<Sub> operations = type.operations.stream().filter(sub -> key(sub.facts().name()).equals(key)).toList();
                yield operations.isEmpty() ? null : new Symbol.Subs(operations, null);
            }
            case Symbol.Value(TypeInfo type) -> value(type, key);
            default -> null;
        };
    }

    Symbol value(TypeInfo type, String key) {
        if (type.facts.kind() == TypeFacts.Kind.TASK || type.facts.kind() == TypeFacts.Kind.PROTECTED) {
            List<Sub> operations = type.operations.stream().filter(sub -> key(sub.facts().name()).equals(key)).toList();
            if (!operations.isEmpty()) {
                return new Symbol.Subs(operations, null);
            }
        }
        TypeInfo component = component(type, key);
        if (component != null) {
            return new Symbol.Value(component);
        }
        List<Sub> found = new ArrayList<>();
        hierarchy(type, current -> {
            current.operations.stream().filter(sub -> key(sub.facts().name()).equals(key)).forEach(found::add);
            return found.isEmpty() ? null : Boolean.TRUE;
        });
        return found.isEmpty() ? null : new Symbol.Subs(found, type);
    }

    private List<String> withs(Region from) {
        List<String> withs = new ArrayList<>();
        for (Region region = from; region != null; region = region.parent) {
            region.withs.forEach(with -> withs.add(with.name()));
            withs.addAll(region.uses);
        }
        return withs;
    }

    TypeInfo type(Region from, String name) {
        if (name == null) {
            return null;
        }
        String cacheKey = from.id + " " + key(name);
        Optional<TypeInfo> cached = typeLookups.get(cacheKey);
        if (cached == null) {
            Symbol symbol = path(from, parts(name), true);
            cached = Optional.ofNullable(symbol instanceof Symbol.Type(TypeInfo type) ? type : null);
            typeLookups.put(cacheKey, cached);
        }
        return cached.orElse(null);
    }

    TypeInfo component(TypeInfo type, String key) {
        return hierarchy(type, current -> current.facts.components().stream()
                .filter(component -> key(component.name()).equals(key))
                .findFirst()
                .map(component -> type(current.region, component.type()))
                .orElse(null));
    }

    List<TypeInfo> supertypes(TypeInfo type) {
        List<TypeInfo> supertypes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (type.facts.parent() != null) {
            names.add(type.facts.parent());
        }
        names.addAll(type.facts.progenitors());
        for (String name : names) {
            TypeInfo supertype = type(type.region, name);
            if (supertype != null && supertype != type) {
                supertypes.add(supertype);
            }
        }
        return supertypes;
    }

    <T> T hierarchy(TypeInfo type, Function<TypeInfo, T> lookup) {
        Deque<TypeInfo> queue = new ArrayDeque<>(List.of(type));
        Set<String> seen = new HashSet<>();
        while (!queue.isEmpty()) {
            TypeInfo current = queue.poll();
            if (!seen.add(current.id)) {
                continue;
            }
            T found = lookup.apply(current);
            if (found != null) {
                return found;
            }
            queue.addAll(supertypes(current));
        }
        return null;
    }
}

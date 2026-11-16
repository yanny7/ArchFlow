package com.yanny.archflow.lang.ada.gpr;

import com.yanny.archflow.lang.ada.gpr.GprParser.Assignment;
import com.yanny.archflow.lang.ada.gpr.GprParser.Attribute;
import com.yanny.archflow.lang.ada.gpr.GprParser.AttributeReference;
import com.yanny.archflow.lang.ada.gpr.GprParser.Case;
import com.yanny.archflow.lang.ada.gpr.GprParser.Concatenation;
import com.yanny.archflow.lang.ada.gpr.GprParser.Expression;
import com.yanny.archflow.lang.ada.gpr.GprParser.External;
import com.yanny.archflow.lang.ada.gpr.GprParser.GprFile;
import com.yanny.archflow.lang.ada.gpr.GprParser.ListValue;
import com.yanny.archflow.lang.ada.gpr.GprParser.Literal;
import com.yanny.archflow.lang.ada.gpr.GprParser.Reference;
import com.yanny.archflow.lang.ada.gpr.GprParser.Statement;
import com.yanny.archflow.lang.ada.gpr.GprParser.TypeDeclaration;
import com.yanny.archflow.lang.ada.gpr.GprParser.When;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public final class GprProject {
    private static final Set<String> LIST_ATTRIBUTES = Set.of("source_dirs", "source_files", "excluded_source_files", "languages", "main");

    private record Directory(String path, boolean recursive) {
        boolean holds(String directory) {
            return directory.equals(path) || recursive && (path.isEmpty() || directory.startsWith(path + "/"));
        }
    }

    private record Sources(List<Directory> directories, Set<String> files, Set<String> excluded) {
    }

    private record Value(String text, List<String> items) {
        static final Value EMPTY = new Value("", null);

        List<String> list() {
            return items != null ? items : text.isEmpty() ? List.of() : List.of(text);
        }
    }

    private static final class Project {
        final GprFile file;
        final String directory;
        final Project extended;
        final Map<String, Value> variables = new HashMap<>();
        final Map<String, Value> attributes = new HashMap<>();

        Project(GprFile file, String directory, Project extended) {
            this.file = file;
            this.directory = directory;
            this.extended = extended;
        }
    }

    private final List<Sources> sources;

    private GprProject(List<Sources> sources) {
        this.sources = sources;
    }

    public static GprProject load(String root, Function<String, String> reader, Map<String, String> scenario) {
        Loader loader = new Loader(reader, scenario);
        if (loader.load(normalize(root)) == null) {
            throw new GprException(root + ": the project file does not exist");
        }
        List<Sources> sources = new ArrayList<>();
        for (Project project : loader.loaded.values()) {
            if (project != null) {
                Sources found = sources(project);
                if (found != null) {
                    sources.add(found);
                }
            }
        }
        return new GprProject(sources);
    }

    public static boolean isAbstract(String file, String text) {
        try {
            return GprParser.parse(file, text).isAbstract();
        } catch (GprException e) {
            return false;
        }
    }

    private static Sources sources(Project project) {
        if (project.file.isAbstract()) {
            return null;
        }
        Value languages = project.attributes.get("languages");
        if (languages != null && languages.list().stream().noneMatch(language -> language.equalsIgnoreCase("ada"))) {
            return null;
        }
        Value dirs = project.attributes.get("source_dirs");
        List<Directory> directories = new ArrayList<>();
        for (String dir : dirs == null ? List.of(".") : dirs.list()) {
            String path = dir.replace('\\', '/');
            boolean recursive = path.endsWith("/**") || path.equals("**");
            path = path.equals("**") ? "." : recursive ? path.substring(0, path.length() - 3) : path;
            if (path.contains(":")) {
                continue;
            }
            String resolved = normalize(path.startsWith("/") ? path : join(project.directory, path));
            if (resolved != null) {
                directories.add(new Directory(resolved.toLowerCase(Locale.ROOT), recursive));
            }
        }
        Value files = project.attributes.get("source_files");
        Value excluded = project.attributes.get("excluded_source_files");
        return new Sources(directories, files == null ? null : lower(files.list()), excluded == null ? Set.of() : lower(excluded.list()));
    }

    private static Set<String> lower(List<String> names) {
        Set<String> lower = new HashSet<>();
        names.forEach(name -> lower.add(name.toLowerCase(Locale.ROOT)));
        return lower;
    }

    public List<String> directories() {
        Set<String> directories = new LinkedHashSet<>();
        for (Sources source : sources) {
            for (Directory directory : source.directories()) {
                if (directory.path().isEmpty()) {
                    return List.of();
                }
                directories.add(directory.path());
            }
        }
        return List.copyOf(directories);
    }

    public boolean contains(String path) {
        return rank(path) >= 0;
    }

    public List<String> select(List<String> paths) {
        Map<String, String> chosen = new LinkedHashMap<>();
        Map<String, Integer> ranks = new HashMap<>();
        for (String path : paths) {
            int rank = rank(path);
            String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            Integer best = ranks.get(name);
            if (rank >= 0 && (best == null || rank < best)) {
                ranks.put(name, rank);
                chosen.put(name, path);
            }
        }
        return List.copyOf(chosen.values());
    }

    private int rank(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        int slash = lower.lastIndexOf('/');
        String directory = slash < 0 ? "" : lower.substring(0, slash);
        String name = lower.substring(slash + 1);
        int rank = 0;
        for (Sources source : sources) {
            boolean named = (source.files() == null || source.files().contains(name)) && !source.excluded().contains(name);
            for (Directory dir : source.directories()) {
                if (named && dir.holds(directory)) {
                    return rank;
                }
                rank++;
            }
        }
        return -1;
    }

    private static String join(String directory, String path) {
        return directory.isEmpty() ? path : directory + "/" + path;
    }

    private static String directory(String file) {
        int slash = file.lastIndexOf('/');
        return slash < 0 ? "" : file.substring(0, slash);
    }

    private static String normalize(String path) {
        Deque<String> parts = new ArrayDeque<>();
        for (String part : path.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return null;
                }
                parts.removeLast();
            } else {
                parts.addLast(part);
            }
        }
        return String.join("/", parts);
    }

    private static final class Loader {
        private final Function<String, String> reader;
        private final Map<String, String> scenario;
        private final Map<String, Project> loaded = new LinkedHashMap<>();
        private final Map<String, Project> byName = new HashMap<>();

        Loader(Function<String, String> reader, Map<String, String> scenario) {
            this.reader = reader;
            this.scenario = scenario;
        }

        Project load(String file) {
            if (file == null) {
                return null;
            }
            if (loaded.containsKey(file)) {
                return loaded.get(file);
            }
            loaded.put(file, null);
            String text = reader.apply(file);
            if (text == null) {
                return null;
            }
            GprFile parsed = GprParser.parse(file, text);
            String directory = directory(file);
            for (String with : parsed.withs()) {
                load(resolve(directory, with));
            }
            Project extended = parsed.extended() == null ? null : load(resolve(directory, parsed.extended()));
            Project project = new Project(parsed, directory, extended);
            loaded.put(file, project);
            byName.put(parsed.name().toLowerCase(Locale.ROOT), project);
            execute(project, parsed.body());
            return project;
        }

        private static String resolve(String directory, String with) {
            String path = with.toLowerCase(Locale.ROOT).endsWith(".gpr") ? with : with + ".gpr";
            return normalize(join(directory, path));
        }

        private void execute(Project project, List<Statement> statements) {
            for (Statement statement : statements) {
                switch (statement) {
                    case Assignment assignment -> project.variables.put(assignment.name().toLowerCase(Locale.ROOT),
                            evaluate(project, assignment.value()));
                    case Attribute attribute -> {
                        if (!attribute.indexed()) {
                            project.attributes.put(attribute.name(), evaluate(project, attribute.value()));
                        }
                    }
                    case Case choice -> {
                        String value = evaluate(project, choice.variable()).text();
                        for (When when : choice.alternatives()) {
                            if (when.others() || when.choices().contains(value)) {
                                execute(project, when.statements());
                                break;
                            }
                        }
                    }
                    case TypeDeclaration ignored -> {
                    }
                }
            }
        }

        private Value evaluate(Project project, Expression expression) {
            return switch (expression) {
                case Literal literal -> new Value(literal.value(), null);
                case ListValue list -> {
                    List<String> items = new ArrayList<>();
                    list.items().forEach(item -> items.addAll(evaluate(project, item).list()));
                    yield new Value(null, items);
                }
                case Concatenation concatenation -> {
                    Value result = null;
                    for (Expression part : concatenation.parts()) {
                        Value value = evaluate(project, part);
                        result = result == null ? value : concatenate(result, value);
                    }
                    yield result;
                }
                case External external -> {
                    String name = evaluate(project, external.name()).text();
                    String value = scenario.get(name);
                    if (value != null) {
                        yield new Value(value, null);
                    }
                    if (external.fallback() == null) {
                        throw new GprException("The scenario variable " + name + " has no value; pass -X" + name + "=VALUE");
                    }
                    yield evaluate(project, external.fallback());
                }
                case Reference reference -> variable(project, reference.names());
                case AttributeReference reference -> attribute(project, reference);
            };
        }

        private static Value concatenate(Value left, Value right) {
            if (left.items() == null && right.items() == null) {
                return new Value(left.text() + right.text(), null);
            }
            List<String> items = new ArrayList<>(left.list());
            items.addAll(right.list());
            return new Value(null, items);
        }

        private Value variable(Project project, List<String> names) {
            Project owner = project;
            String name = names.getFirst();
            if (names.size() == 2) {
                owner = byName.get(names.getFirst().toLowerCase(Locale.ROOT));
                name = names.get(1);
            } else if (names.size() > 2) {
                return Value.EMPTY;
            }
            for (Project current = owner; current != null; current = current.extended) {
                Value value = current.variables.get(name.toLowerCase(Locale.ROOT));
                if (value != null) {
                    return value;
                }
            }
            return Value.EMPTY;
        }

        private Value attribute(Project project, AttributeReference reference) {
            if (reference.prefix().size() != 1) {
                return Value.EMPTY;
            }
            String prefix = reference.prefix().getFirst().toLowerCase(Locale.ROOT);
            Project owner = prefix.equals("project") ? project : byName.get(prefix);
            if (owner == null) {
                return Value.EMPTY;
            }
            if (reference.attribute().equals("project_dir")) {
                return new Value(owner.directory.isEmpty() ? "/" : "/" + owner.directory + "/", null);
            }
            Value value = owner.attributes.get(reference.attribute());
            if (value != null) {
                return value;
            }
            return LIST_ATTRIBUTES.contains(reference.attribute()) ? new Value(null, List.of()) : Value.EMPTY;
        }
    }
}

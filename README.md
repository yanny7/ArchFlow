# Archflow

Archflow shows the architecture of a Java, TypeScript, JavaScript or Ada codebase as one interactive graph with levels,
and how that architecture changed between two commits, without reading the code diff. It comes as a core library, a
command line, a web viewer and an IntelliJ plugin.

## Features

- **One graph with levels.** Packages (directories in TypeScript), modules (TypeScript files and namespaces, Ada
  packages), types and methods are boxes that open to what they contain. Edges are calls, dependencies and overrides,
  read from the source; an edge between closed boxes is merged into one.
- **Java, TypeScript, JavaScript and Ada in one graph.** TypeScript imports resolve through relative paths, workspace
  packages (the `name` in `package.json`) and re-exports; a JSX element is a call of its component. A function
  component opens like a class component: its named handlers (`const onSave = useCallback(…)`) and nested functions
  are methods inside it, and passing one (`onClick={onSave}`) counts as a call. Ada names resolve
  through `with`, `use`, parent units, generic instances, renamings and the prefixed notation `Obj.Op`.
- **GNAT projects.** Given a `.gpr` project and its scenario variables (`--project kernel.gpr -XTARGET=…`), Archflow
  evaluates its source directories through `with`, `extends` and `case`, and reads only the Ada sources it builds;
  a file name found in several source directories is read from the first, as GNAT does. In the plugin, a commit
  whose changes the chosen project does not read shows the project that reads them and names the other projects
  with changes, and Follow caret offers the projects of a file outside the shown one.
- **Diff between commits.** Nodes and edges are marked added, removed, changed or changed inside, so a diff reads
  top-down by opening only what is marked. Show → Picked narrows the graph to the changes, to nodes found by
  name or to the ends of an edge, and grows it by the callers and callees of a chosen node, which gather in closed
  boxes until opened; when there are several, a dialog with checkboxes chooses which. Each node there counts its
  callers and callees not shown yet (`←212 →9`). Going to a node opens only its path: the other contents of each box
  on the way merge into one `n more` node, which a click opens to choose from.
- **Excluded nodes.** A right click excludes a node (a library's package or directory, a type) with everything inside
  it; the list is kept, editable in the sidebar, accepts `*`, and the changes inside excluded nodes are still counted.
  `archflow html --exclude ID` starts the page with such a list.
- **Flowcharts.** A method opens as a flowchart of its calls, branches, loops, returns and throws. For a changed
  method, the flowchart merges both versions and marks the added and removed steps.
- **Views.** All functions, an outline that hides short methods and carries calls through them, and type
  dependencies.
- **No change to the analysed code.** No annotation, dependency or build step; sources are read from git objects,
  so no commit is ever checked out.
- **IntelliJ plugin.** A tool window with the graph, a commit picker, "Show in Archflow" from the editor and from the
  VCS log, Follow caret (the node under the caret shows even when it is not picked), and Ctrl+click or F4 to open the source of a node or edge, or the diff of its file when it
  changed. The tool window loads one view at a time and the flow and places of what is picked on demand, so a
  codebase of a million lines fits in it.

## Requirements

- Java 25
- IntelliJ IDEA 2026.3 or newer for the plugin

## Build

```sh
./gradlew build                  # compile every module and run the tests
./gradlew :cli:installDist       # install the CLI as cli/build/install/archflow/bin/archflow
./gradlew :plugin:runIde         # start an IDE with the plugin
./gradlew :plugin:publishLocal   # put the plugin zip and updatePlugins.xml into repository/
```

To install the plugin, add `repository/updatePlugins.xml` as a custom plugin repository in the IDE
(Settings → Plugins → Manage Plugin Repositories), or install the zip from disk.

## Command line

```text
archflow <command> [options]
  model [REV]          the view of a commit, or of the working copy without REV
  diff FROM [TO]       changes of the view from FROM to TO, or to the working copy without TO
  log FROM..TO         the commits of a range that change the view, with their changes
  html [REV | FROM TO] a page with every view of REV, or of the working copy, or of the diff FROM TO
```

For example, `archflow html HEAD~1 HEAD --path src/main/java` writes `archflow.html`, a self-contained page with
the diff of the last commit. Run `archflow` without arguments for every option.

## Modules

| Module   | Content                                                                                    |
|----------|--------------------------------------------------------------------------------------------|
| `core`   | model, extraction (JavaParser, tree-sitter), linking, views, diff, git (JGit), viewer data |
| `cli`    | the command line                                                                           |
| `viewer` | the page: HTML, CSS, JavaScript and the vendored Cytoscape.js and ELK                      |
| `plugin` | the IntelliJ Platform plugin                                                               |

## Limitations

- Calls are resolved from the source set alone, as far as declared types go: there is no classpath and no
  compilation. A call that cannot be resolved stays in the graph as unresolved.
- A method whose name changes shows as removed and added.
- Java, TypeScript (`.ts`, `.tsx`), JavaScript (`.js`, `.jsx`, `.mjs`) and Ada (`.ads`, `.adb`) are read. A call
  between languages stays external. Two languages may share a package name, but a module, type or method that two
  languages declare under the same name stops the build with both places; narrow the source paths to avoid it.
- In Ada, a call is matched to an overload by the number of its arguments and the types of those that are typed
  locals; a parameterless function called without a name prefix is found only when it is not shadowed by a local; a
  call through an access-to-subprogram value is unknown. Without `--project`, a unit name that two files declare is
  taken from the first.
- In TypeScript, CommonJS (`require`, `module.exports`) and `paths` aliases of `tsconfig.json` are not resolved, a
  type the compiler would infer is unknown, and a class implements an interface only through `implements`.
- TypeScript and Ada are parsed by tree-sitter, whose native libraries are bundled for Windows x64, Linux and macOS
  (x64 and arm64).

## License

[MIT](LICENSE). The vendored viewer libraries keep their own licenses (MIT and EPL-2.0), listed in
[THIRD_PARTY.md](viewer/src/main/resources/com/yanny/archflow/viewer/lib/THIRD_PARTY.md).

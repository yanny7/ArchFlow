# Archflow

Archflow shows the architecture of a Java, TypeScript, JavaScript or Ada codebase as one interactive graph with
levels, and how that architecture changed between two commits. It is a core library, a command line, a web viewer and an
IntelliJ plugin.

## Commands

- `./gradlew build` compiles every module and runs the tests.
- `./gradlew :cli:installDist` installs the CLI as `cli/build/install/archflow/bin/archflow`. Run it without arguments
  for its usage. `html` writes one self-contained page (`model`, `diff` and `log` print text).
- `./gradlew :plugin:runIde` starts an IDE with the plugin.
- `./gradlew :plugin:verifyPlugin` runs the Plugin Verifier against IntelliJ IDEA 2026.3. It is not part of `build`;
  its first run downloads about 1.3 GB.
- `./gradlew :plugin:publishLocal` puts the plugin zip and `updatePlugins.xml` into `repository/` (ignored by git).
  The IDE lists `repository/updatePlugins.xml` as a custom plugin repository and offers each newer build as an update.
  The version is `0.1.<number of commits>`, so only a committed change reaches the IDE as an update.

## Toolchain

- Java 25 for every module; IntelliJ IDEA 2026.3 (build 263) is the IDE target and the plugin's `since-build`.
- Gradle 9 wrapper, multi-module, Groovy DSL; the IntelliJ Platform Gradle Plugin 2.x builds `plugin`.
- JavaParser (Java extraction), tree-sitter-ng with the TypeScript, TSX and Ada grammars (TypeScript, JavaScript and
  Ada extraction), JGit (git), Gson (JSON), JUnit (tests), pinned in `gradle/libs.versions.toml`.
- tree-sitter-ng loads native libraries from its jars (Windows x64, Linux and macOS on x64 and arm64) through JNI;
  the tests and the CLI run with `--enable-native-access=ALL-UNNAMED`.
- Cytoscape.js, ELK (elkjs) and cytoscape-elk are vendored in `viewer/src/main/resources/.../lib`, so the plugin works
  offline; their versions and licenses are in `THIRD_PARTY.md` next to them.

## Ground rules

- **The diff is the product.** Showing the current architecture is the means; the purpose is to show what changed
  between two commits, and which commits changed it, without reading the code diff.
- **One graph with levels.** A node is a box that opens to the nodes it contains. A collapsed box whose inside changed
  says so, so a diff reads top-down by opening only what is marked.
- **The model holds everything, views are projections.** The extractor records every package, type, method, call,
  branch, loop and dependency. A new view is a new projection, never a change to the extractor.
- **The analysed code needs no change.** No annotation, dependency or build step is added to the analysed project.
- **Edges come only from the code.** Calls, dependencies and branches are read from the source, never declared.
- **Resolution goes as far as declared types.** The linker resolves a call from the source set alone: imports,
  supertypes, the declared types of fields, locals and parameters, and the return types of the source set's methods.
  There is no classpath and no compilation. Of several overloads, a call takes the first whose parameters accept the
  argument types it knows. In TypeScript, imports resolve relative paths, workspace packages (the `name` and entry of a
  `package.json`), re-exports and `export =`; a local is typed by its annotation, by `new`, `as` or by the declared
  return type of a source function, and a name destructured from a typed value (`({store}: Props)`) by the type of
  that member. In Ada, a name is looked up in the declarations of its package and its parents,
  then in the packages its `use` clauses name, then among library units; a generic instance stands for its generic,
  a renaming for what it renames, and `Obj.Op` for a primitive operation of `Obj`'s type (also through components,
  discriminants and access types). Overloads are chosen by argument count, then by the types of arguments that are
  typed locals.
- **Unknown is a value, not a failure.** A call that cannot be resolved stays in the model as unresolved, and a call
  into code outside the source set stays as external. Extraction of the rest goes on.
- **One extractor for every commit.** The working copy and the history go through the same code.
- **Same input, same bytes.** A model is serialised in a stable order, so a model is cached by commit forever.
- **Core computes, the viewer shows.** `core` computes every view, diff, flow, flowchart and place in the code, and is
  tested there. The viewer's own graph logic is only the mapping of edges to the nearest visible ancestors and the
  visibility filters (focus, Show, Tests and Excluded).
- **Bad architecture is raised, not worked around.** When code turns into spaghetti or a design costs time or memory,
  it is pointed out with a proposal before the work goes on.

## Architecture

- **Modules.** `core` (model, extraction, linking, projections, diff, git, viewer data), `cli`, `viewer` (the page:
  HTML, CSS, JS and the vendored libraries, assembled by `ViewerPage`), `plugin` (IntelliJ Platform). Everything
  except `plugin` runs without IntelliJ.
- **Layers in `core`** (`com.yanny.archflow`):
  - `model` knows no source language and no git: nodes, edges, flows, sites, `FlowText`, `FlowChart`, `ModelDump`.
  - `lang`: a `Language` is an extractor and a linker for the file name suffixes it reads (`suffixes()`, which may
    name a whole file such as `package.json`); `Languages` lists them and `ModelBuilder` collects what a linker makes.
    Each language has its own facts and name resolution; they share the flow facts (`FlowFact<C>`, where only the
    call `C` is the language's own `CallFact`), their conversion to steps (`ModelBuilder.steps`) and how calls and
    dependencies become edges and sites (`ModelBuilder.call`, `depend`: a dependency between a node and a node inside
    it is left out). `ModelSource` links each language's files alone and merges the models (`Model.merge`); a call
    between languages stays external. Two languages may share a package; any other node id that two languages make
    is an error naming both places, since merging them would mix two units.
  - `lang.java.extract` and `lang.java.facts`: the extractor (JavaParser) turns one file into syntax facts. Facts
    hold names as written, never resolved targets, because a target depends on other files.
  - `lang.java.link`: the linker turns the facts of a source set into a model (`TypeIndex`, `CallResolver`,
    `Linker`).
  - `lang.ts.extract`: tree-sitter parses `.ts` with the TypeScript grammar and `.tsx`, `.js`, `.jsx`, `.mjs` with the
    TSX grammar. One query captures every node the extractor reads; the captures nest by their byte ranges into a
    small tree (`CaptureTree`) that is walked in Java, because each JNI call on a node costs about 2 µs. `package.json`
    files are facts too (their `name` and entry).
  - `lang.ts.link`: `TsIndex` (modules, workspace packages, scopes, exports, hierarchy), `CallResolver`, `TsLinker`.
  - `lang.treesitter`: what TypeScript and Ada share, the `Grammar` (language, query, field ids) and the
    `CaptureTree`.
  - `lang.ada.extract` (`AdaExtractor`, `AdaReader` for declarations, `AdaFlow` for bodies) and `lang.ada.link`
    (`AdaIndex`: regions of packages merged from spec, body and subunits, types, overloads, lookup; `AdaLinker`).
    tree-sitter-ada makes each `with` and `use` clause its own compilation unit; they belong to the next unit.
  - `lang.ada.gpr`: a parser and evaluator of GNAT project files (`with`, `extends`, typed and untyped variables,
    `external`, `case`, `&`, `Project'Project_Dir`, `Source_Dirs` with `/**`, `Source_Files`,
    `Excluded_Source_Files`; packages are skipped). `AdaLanguage` offers it through the `Language` project hooks. As
    in GNAT, a file name is read once: from the first source directory of the root project, then of the projects it
    withs or extends, so an extending project overrides the files of the extended one.
  - Project files: a language may read a project file (`projectSuffix()`, `offersProject`, `project` returning a
    `SourceSet`: its directory prefixes and the choice of the files it reads among those listed under them).
    `ModelSource` takes `Sources` (paths, project, scenario); with a project, the language of the project file reads
    the sources the project names and the other languages only those under the paths. `ProjectIndex` evaluates every
    project file of a commit or of the working copy (a project the scenario cannot evaluate reads nothing) and answers
    which projects read a file and which few projects cover a set of files. `history`, `cli` and `plugin` know no
    language.
  - `view` and `diff` work on models only. `json` serialises a model. `git` reads sources through JGit. `history`
    caches facts and models and builds the architecture log. `present` turns models into the viewer's JSON
    (`ViewerData` holds its shapes, `ViewerSession` computes each view on first use and answers the page's questions).
- **Model.**
  - Nodes: package, module, type and method, each with its parent and source location; a method also has its number
    of lines. A package is only a namespace; a module is a unit that is not a class but holds methods, types and
    dependencies (an Ada package, a TypeScript file) and may nest. Java makes no modules. Field initializers and
    initializer blocks are the methods `<clinit>` (static) and `<instance-init>`; a record's component accessors are
    methods even when not written.
  - Edges: call, dependency, and override from a method to each method it overrides or implements. A call through an
    interface or a superclass targets the declared method; views carry it on to the overriding methods.
  - Directories (TypeScript and Ada): every directory that holds sources, and every directory above it, is a package
    with its path as id (`src/app` inside `src`; `ModelBuilder.directories`), so a large codebase opens with a few
    boxes. A directory whose path equals the id of one of the language's nodes is left out.
  - TypeScript: a file is a module with its path as id (`src/app/view.tsx`) in the package of its directory, a
    namespace a module in it; a class, interface, enum or type alias is a type (`src/app/view.tsx.View`). A method's id
    is `name()` without parameters, since TypeScript has no overloads: `constructor()`, `get x()`, `set x()`, module
    code and static fields `<clinit>()`, instance fields `<instance-init>()`. A const or class field initialised with
    a function, also inside a call (`memo(() => …)`), is a method. Inside a function, a named nested function (a
    `function` declaration, a const initialised with a function, or with a call whose first argument is a function
    and whose callee is no local, such as `useCallback(() => …)`) is a method inside it
    (`src/app/view.tsx#List()$onSave()`), so a function component opens like a class component. A call of it, and a
    reference to it as an argument, array element, property value, JSX expression, return value or assigned value
    (`onClick={onSave}`), is a call. Any other nested function, such as `useEffect(() => …)`, is part of the flow
    around it. A JSX element of a component (capitalised or `A.B`) is a call: of a function, or of
    a class's `render()`. A call through an interface targets its method; `new` of a class without a constructor
    targets the class.
  - Ada: a package (spec, body and subunits together) or a library subprogram is a module whose id is its name as
    declared (`Shapes.Circles`); a child or nested package is a module inside its parent, a library unit is in the
    package of the directory of its body (or spec). A tagged type, interface,
    task or protected type (or single task or protected object) is a type. A subprogram whose first parameter is of a
    tagged type of the same package is a method of that type, an entry or protected operation a method of its task
    or protected type, any other subprogram a method of the package; the id holds the simple names of the parameter
    types (`Shapes.Circles.Shape#Draw(Shape,Natural)`). A task body is the method `<body>()`, package body
    statements `<clinit>()`. A primitive operation overrides the operation of the same name and number of parameters
    in each ancestor. `procedure Call` statements are calls; a function call or a name in an expression is a call
    only when it resolves to a source function, since it may also be an array, a conversion or an object. A renaming
    subprogram calls what it renames. A `select` and each exception handler are branches; a nested subprogram is
    part of the flow around it. Dependencies come from `with` (site `with`), generic instances (`instantiation`),
    renamings (`renames`), parameter, result, component and parent types, and calls.
  - A lambda or method reference implements the one abstract method of a source interface when its target type shows
    in the syntax: a field or local initialised with it, directly or as an argument of the initializer's call, or a
    `return` of a method returning that type. A method reference then overrides the interface method; a lambda becomes
    a method inside its enclosing method (`a.A#<clinit>()$lambda1`) with its own flow.
  - Flow of each method: its body reduced to calls, branches, loops, returns and throws, with the source text of every
    condition.
  - Sites: every dependency edge keeps the places in the code that make it, each with its kind (call, field, import,
    parameter, return, supertype, and in Ada with, instantiation, renames). Call and override places come from the
    flows and node locations.
- **Views** are projections from a model to a model (`View`): all functions, outline and dependencies.
  - Options: `minLines` (default 10) and whether external calls show.
  - The outline keeps packages, modules, types and every method of at least `minLines` lines. A call to a hidden method is
    carried on to the visible methods it reaches, through further hidden methods and from a hidden method to the
    methods that override it. The outline hides unresolved calls unless external calls show.
  - A view keeps a branch or loop only when it holds a call the view shows. Returns and throws stay in the model only.
- **Diff.** Nodes are matched by identity: the qualified name, and for a method also the signature. A renamed or moved
  node is removed and added; the one exception is a type that loses one method and gains one of the same name, which
  is one method whose parameters changed. Nodes are added, removed, changed or changed inside; edges added or removed.
  A method is changed only when its own code changed: its parameters, or its flow in the full model. Calls that a view
  carries on through hidden methods or to overriding methods change only edges, so a new override marks no caller.
  The list of changes leaves out the edges of an added or removed node; the diff itself keeps them for the viewer.
- **Flowchart of a changed method** merges its flow before and after. Level by level, steps are paired by kind and
  text (a call by its target, a branch by its subject and its arms by condition, a loop by its header), preferring
  identical steps. An unpaired step is added or removed and stands in the flow where it was; a paired branch or loop
  with such a step inside is changed inside.
- **Performance.** A commit's sources come from git objects; the working copy is never checked out. Facts are cached
  by file content in memory and on disk (`FactCache`, `facts/` next to the models, one Java-serialised file per
  file content and `FORMAT`, so every fact record is `Serializable`), models by commit and sources (bump
  `ModelSource.FORMAT` as its comment says) on disk, and in memory only the last two (a diff's From and To). The
  architecture log keeps only the previous commit's model and projection. Sources that are not valid UTF-8 are decoded with replacement
  characters, in commits and in the working copy alike.

## Viewer

- The page receives everything as JSON and knows no Java. Hooks: `archflowLoad(data)`, `archflowTheme(theme)`,
  `archflowMessage(text)`, `archflowReveal(file, line, exact, following)`, `archflowAnswer(id, result)`,
  `archflowElsewhere(file, project, projects)`; the host may provide `archflowOpen(file, line, commit)`,
  `archflowDiff(file, line, before, after, removed)`, `archflowQuery(id, session, request)`,
  `archflowProject(project, reveal)` and `archflowExclude(exclude)`. Data reaches the page through `ViewerPage.parse`
  (a `JSON.parse` of a string literal).
- The page reads its data from one source with four asynchronous questions: the graph of a view (nodes without flow,
  edges without places, changes), the flow and flowchart of a node, the places of edges, and what a line of a file
  locates. A page from `archflow html` embeds every answer (`ViewerSession.embedded`) and locates nothing; in the
  plugin, `archflowLoad` gets only the title, commits, view names and a session number, and every question goes to
  the host (`archflowQuery`, answered by `archflowAnswer`) for the current session. A view loads when it is shown,
  details when a node or edge is picked, so the page holds one view's graph, never every flow and place (a kernel of
  a million lines: 15 MB for the outline instead of 191 MB for everything). Every answer that arrives after the
  selection, view or session it was asked for has changed is dropped.
- An edge is drawn between the nearest visible ancestors of its two ends; edges merge between collapsed boxes.
- Each fact has its own visual channel: node kind by fill and shape, edge kind by line pattern and arrow, change by
  color only (node border, edge line), selection by a full border on nodes and a halo on edges. A collapsed node shows
  `[n]` children. The legend explains every style.
- Colors come from the Ant Design palette (`viewer.css`): added green, removed red, changed orange, changed inside
  yellow, selection blue. A selected node and an edge in focus take the main shade (step 6 of the light palette, 7 of
  the dark one); an unselected node and a faded edge take the secondary shade (step 3, or 5 of the dark palette).
  Node fills take step 1: a type blue, a module purple (with rounded bottom corners), a package grey.
- The last expanded node is the focus: edges that neither start nor end inside it fade.
- Show: All, or Picked: a set of nodes the user builds, which survives switching between the two. A picked box
  counts with everything inside it; the ancestors of picked nodes show as boxes whose `[n]` counts only shown
  children. Changes picks the changed nodes and the ends of changed edges and opens their boxes; Clear picks nothing.
  A node's actions (right click and the details): Show only this; Add callers / callees (users / used with only
  dependency edges, incoming / outgoing with mixed kinds), the neighbours one edge away over the enabled kinds that
  are not shown yet, with their count, chosen in a dialog with checkboxes (all ticked, a filter, All and None) when
  there are several; Remove (a node inside a picked box splits the box into its other children).
- Revealing a node (Find, the change list, the caret, "Show in Archflow", undo) opens the closed boxes on its path
  only partly: a box shows the child on the path, and its other shown children (when there are at least three) merge
  into one dashed node `n more` whose edges merge like those of a closed box. A click on it chooses in the same
  dialog which of them to show, its right click offers Show all; a double click or Expand opens a box fully.
  Added neighbours open no box, so they gather in the nearest closed box and their edges merge. In Picked, a node
  without open children shows in its label how many neighbours of each direction are not shown (`←212 →9`), counted
  from its shown contents only. An edge's action (right click and the details): Show only this edge (or these n
  merged edges), which picks the ends of the edges it merges and opens no box. Find, a node chosen
  from the change list, and "Show in Archflow" add the node to Picked. Follow caret shows the node under the caret
  next to Picked without adding it, and the next caret move replaces it, so typing never fills Picked; an action on
  that node (Add callers or callees) picks it. Clear, Changes and the Show only actions drop it. Loading a diff of
  other commits than the shown ones picks its changes. Neighbours and counts are computed in the page from the view's
  edges (a visibility filter).
- Projects (`data.projects` of a diff with a project): the Changes section says when the host showed another project
  than the chosen one because the chosen one reads none of the changed files, and names the other projects that
  cover the rest of the changed files with their count of files, as links that ask the host to show that project
  (`archflowProject(project, false)`). `archflowElsewhere(file, project, projects)` shows a bar above the graph: the
  file under the caret is not in the shown project, with a button for each project that reads it
  (`archflowProject(project, true)`); the next reveal or load hides it.
- Find searches the names and ids of the view's nodes (exact name, then prefix, then part of the name, then of the
  id) and reveals the chosen one.
- An edge under the mouse is highlighted with its two ends and a tip names them as links (go to the node) with the
  number of merged edges; a double click on an edge zooms to both ends.
- Tests: the language of a file decides whether it is a test (`Language.isTest`); in Java, a type or method from a
  source set whose name holds `test` (`src/test`, `src/integrationTest`) is a test; in TypeScript and JavaScript, a
  file under a `test`, `tests`, `__tests__` or `__mocks__` directory or named `*.test.*` or `*.spec.*`; in Ada, a file
  under a `test`, `tests` or `testsuite` directory or a unit named `test_*`, `*_test` or `*_tests`. Unless Tests
  is ticked, tests, boxes holding only tests, and their edges and changes are hidden, and a box changed inside only by
  hidden tests is not marked.
- Excluded: a list of node ids (`data.exclude`, then kept by the page) hides like Tests each node it names with
  everything inside it; an entry that is no node of the view hides the ids under it (`org.apache` hides
  `org.apache.commons` when no node `org.apache` exists, as Java packages nest only through packages with sources), and
  `*` matches any text of the whole id. A node's right click excludes it (with Undo in the bar), the sidebar lists the
  entries (an entry that matches nothing in the view is struck through), adds one by hand and shows the excluded nodes
  for a while; the Changes heading counts the changes inside excluded nodes. Each change of the list goes to
  `archflowExclude(exclude)`. The model is not changed, so names still resolve through excluded code.
- Nodes cannot be dragged; a drag anywhere pans. Expanding keeps the zoom and holds the toggled node in place.
  Selections and changes of Show form one trail with undo and redo (buttons top right, Ctrl+Z, Ctrl+Shift+Z or
  Ctrl+Y). A right click selects without moving the view.
- Source: Ctrl+click, F4 or the Source button opens a node, or an edge with one place; a click on an edge lists its
  places in the details (of its first 50 merged edges, changed ones first, so an edge of ten thousand calls asks
  for and draws only those); a right click offers places and node actions. In a diff, a changed node or edge (and each of
  its places in the details) opens the diff of its file instead; the right click on a changed node still offers its
  source. A picked change of an edge selects both ends and draws that edge even when its kind is switched off.
- A method opens as a flowchart over the graph (double click on a method without children, or the details button).
  Its boxes take the change colors by border, like nodes; a throw is an octagon.
- Layout: ELK lays out only the visible part, in a web worker (on the page's thread when no worker starts); a newer
  layout cancels an older one, and a render changes only the elements that appear or go. Any render of over 1000 nodes
  (All with many boxes open, a large Picked set) asks first in a dialog over the graph, which the next render, Cancel
  or Escape closes. Nothing animates continuously, since every frame redraws the whole canvas.
- Cytoscape's style cache is cleared only for the restyled element and its edges (`cheapStyleCache`), so a style on a
  box must never change what its contents inherit (visibility, opacity, display).
- The viewer has no automated tests; check it in a browser with a page from `archflow html`.

## Plugin

- A tool window shows the viewer page in JCEF (the bundled plugin `com.intellij.modules.jcef`) with a toolbar: Single
  commit, From (none or a commit), To (working copy or a commit), source path prefixes, Project (a `.gpr`) and its
  scenario (`NAME=VALUE …`), `minLines`, Show and Follow caret. Single commit hides From and compares To with its
  first parent, or the working copy with HEAD.
- `ArchflowPanel` runs the builds and listens to the IDE (saved files, the caret); `ArchflowToolbar` holds the fields
  and turns them into a selection (the settings parse the scenario); `ViewerBridge` owns the JCEF browser, the page's
  hooks and the scripts sent to it.
- The project is picked from a filtered popup of the repository's project files that their language offers (GNAT
  projects that are not abstract), listed in the background when the tool window opens; the project fields are hidden
  in a repository without one.
- A build runs as a cancellable background task that shows its phase and the files parsed of those not yet parsed
  (`Progress`); a newer build cancels the older one. The service keeps one `FactCache` for every `ModelSource`, so
  switching the project, scenario or paths parses only files it has not seen.
- A commit is picked from a popup that searches every commit reachable from HEAD by hash prefix and message, loads
  them a page at a time as the list scrolls, and also accepts any revision git resolves (branch, tag, `HEAD~3`).
- "Show in Archflow" in the VCS log's context menu (the bundled plugin `com.intellij.modules.vcs`) shows one selected
  commit as a single commit, and several as the range from the lowest selected row to the highest. Compiling against
  the VCS log API needs both `bundledPlugin 'com.intellij.platform.vcs'` and `bundledModule
  'intellij.platform.vcs.shared'` (which holds `Hash`).
- A diff with a project first lists the changed files of the project's language that exist in To. When the project
  does not read them all, `ProjectIndex` evaluates every project of To (a few seconds, kept for the last two commits
  or working copies): when the project reads none of them, the project that reads the most is built instead and the
  toolbar shows it; the projects that cover the rest go to the page (`ViewerData.Projects`), and a link there
  switches the project and rebuilds.
- With a project, Follow caret first asks which projects of the working copy read the file under the caret (the
  index is kept until a project file changes); a file of the project's language that the shown project does not
  read shows the bar of `archflowElsewhere` instead of a reveal, and a button there switches the project, rebuilds and
  then reveals the caret. "Show in Archflow" switches at once to the one project that reads the file, or asks in a
  popup when several do.
- `archflowOpen` opens the working copy's file, or a read-only copy of the commit's version (named `name @ commit.ext`,
  so the IDE picks its file type by the extension); a removed node or edge
  opens from the From commit. `archflowDiff` shows the IDE's diff of the file from the From commit to the To commit or
  the editable working copy, with an empty side where the file does not exist, scrolled to the line on the From side
  for a removed node or edge and on the To side otherwise. A file that is the same on both sides opens as its source,
  with a note in the status bar.
- With To on the working copy, a saved source file (or `package.json` or `.gpr`) under the project rebuilds the model
  after 1.5 s.
- "Show in Archflow" (editor menu) and Follow caret call `archflowReveal`: the page asks the host what the line
  locates (`ViewerSession.locate`: the edges used on that line, the nodes holding it from the innermost, the types and
  modules of the file, and the innermost node of All functions) and selects the first that is not hidden: an edge
  used on that line (a call, a field type or an import), else the innermost node holding the line, else the type of
  the file. A
  declaration line selects its method or type. Lines are exact for the working copy, or when the editor text equals
  the file in the To commit; otherwise only the type is selected. Following the caret leaves the trail as it is.
- Settings (paths, project, scenario, `minLines`, follow caret, the excluded nodes) are in `.idea/archflow.xml`;
  models and facts are cached in `archflow/` of the IDE's system directory, which File → Invalidate Caches deletes
  (`ArchflowCachesInvalidator`). The platform's `slf4j` is used, so the plugin bundles none.

## README

- `README.md` describes Archflow for its users: features, requirements, build, the command line, modules and
  limitations. A change users can see (a feature, a command, an option, a limitation) updates it.

## Tests

- Fixtures are small Java sources in `core/src/test/resources/fixtures/<name>`, TypeScript ones in
  `fixtures/ts/<name>` and Ada ones in `fixtures/ada/<name>`. A test compares a text dump of a model,
  a projection, a diff or viewer data with the expected lines, one line per source line.

## Not supported

- A lambda passed as an argument to a source method whose parameter is a source interface is not recognised as an
  implementation, because the parameter type is known only after linking.
- Source roots are path prefixes, so a log across a commit that moves the sources needs other prefixes and is not
  supported.
- The projects of a diff are found from the files that exist in To, so a file removed in To counts for no project.
  One graph never holds several projects: two projects may hold different units of one name.
- A method whose name changes shows as removed and added; only a changed parameter list is paired.
- In the flowchart of a changed method, a changed arm condition shows as one arm removed and one added, an implicit
  `else` of the old version is not drawn, and a removed step after a new `return` or `throw` has no arrow into it.
- In TypeScript: CommonJS (`require`, `module.exports`), `paths` aliases of `tsconfig.json`, types the compiler infers
  (a local initialised by an unknown expression, a name destructured from such a local, an index signature), a
  reference to a nested function in any other place (`if (onSave)`, `` `${total}` ``), a class implementing an
  interface without `implements`, and the members of an object literal outside a method.
- In Ada: overload resolution by the types of expressions other than typed locals, calls of operators, calls through
  access-to-subprogram values, generic formal subprograms (external), `use type`, attribute subprograms, and in
  project files `Source_List_File`, aggregate projects and `GPR_PROJECT_PATH`.
- Kotlin sources, data flow (where values are defined and used), rules checked against the model, and `@Arch`
  annotations naming nodes are not implemented.

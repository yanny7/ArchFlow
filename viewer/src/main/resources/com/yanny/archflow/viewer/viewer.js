(function () {
    'use strict';

    const VIEW_LABELS = {'outline': 'Outline', 'all-functions': 'All functions', 'dependencies': 'Dependencies'};
    const EDGE_KINDS = ['call', 'override', 'dependency'];
    const DEFAULT_KINDS = {'outline': ['call', 'override'], 'all-functions': ['call', 'override'], 'dependencies': ['dependency']};
    const FIT = {fit: true};
    const PADDING = 20;
    const FOCUS_ZOOM = 1.5;
    const HALO = 0.25;
    const BORDER = {width: 2, chosen: 3};
    // The label of a box is drawn above its bounds, so the box ELK places must also hold the labels of its children.
    const BOX_PADDING = '[top=32,left=14,bottom=14,right=14]';
    const TRAIL_LENGTH = 100;
    const METHOD_RADIUS = 12;
    const TAP_DISTANCE = 4;
    const MENU_PLACES = 10;
    const CHART_LABEL = 70;
    const CHART_ROW = 60;
    const CHART_ZOOM = {min: 0.7, max: 1.5};

    const FONT = {method: 10, other: 11};
    const OPEN_LIMIT = 1000;

    cytoscape.use(cytoscapeElk);
    const elkWorker = startElkWorker();
    let layouts = 0;

    const state = {data: null, graph: null, byId: new Map(), children: new Map(), expanded: new Set(), kinds: new Set(), selected: null, partner: null, change: false, focus: null, shown: null, tests: false, hidden: new Set(), calm: new Set(),
        exclude: null, showExcluded: false, excluded: new Set(), excludeUsed: new Set(),
        loads: 0, loading: false, ticket: 0, reveals: 0, details: new Map(), sites: new Map(),
        picking: false, picked: new Set(), pickedShown: new Set(), caret: null, pickChanges: false, edgesOf: new Map(), partial: new Map()};
    const REST = '\u0001rest';
    const PARTIAL_MIN = 3;
    const EDGE_DETAILS = 50;
    const CHOOSER_ROWS = 300;
    const chooser = {items: [], checked: new Set(), apply: null};
    const SEARCH_RESULTS = 30;
    const TIP_DELAY = 400;
    const found = {items: [], active: -1};
    const queries = {next: 0, waiting: new Map()};
    let source = null;
    const measure = document.createElement('canvas').getContext('2d');
    const cy = cytoscape({container: document.getElementById('graph'), style: styles(), autoungrabify: true, autounselectify: true});
    cheapStyleCache();
    const chart = {cy: null, id: null};
    const trail = {entries: [], index: -1};
    let pendingReveal = null;
    let pendingMenu = null;
    let warned = null;

    const graphDrag = panOnDrag(cy);
    cy.on('tap', 'node, edge', event => {
        if (graphDrag.moved()) {
            return;
        }
        if (isRest(event.target.id())) {
            openRest(boxOfRest(event.target.id()));
            return;
        }
        pick(event.target);
        const original = event.originalEvent;
        if (original && (original.ctrlKey || original.metaKey)) {
            openSource();
        }
    });
    cy.on('tap', event => {
        if (event.target === cy) {
            closeMenu();
        }
    });
    cy.on('cxttap', 'node, edge', event => {
        if (isRest(event.target.id())) {
            const box = boxOfRest(event.target.id());
            showMenu([menuItem('Choose…', () => openRest(box), true),
                menuItem('Show all (' + hiddenChildren(box).length + ')', () => showAllInside(box), true)], event.renderedPosition);
            return;
        }
        const started = layouts;
        pick(event.target);
        if (layouts === started) {
            openMenu(event.target, event.renderedPosition);
        } else {
            pendingMenu = event.target.id();
        }
    });
    cy.on('viewport', closeMenu);
    document.getElementById('stage').addEventListener('contextmenu', event => event.preventDefault());
    document.addEventListener('mousedown', event => {
        if (!document.getElementById('menu').contains(event.target)) {
            closeMenu();
        }
    });
    document.getElementById('source').addEventListener('click', () => openSource());
    cy.on('dbltap', 'node', event => {
        const id = event.target.id();
        if (isRest(id)) {
            return;
        }
        if (state.children.has(id)) {
            toggle(id);
        } else {
            openChart(id);
        }
    });
    cy.on('dbltap', 'edge', event => zoomTo(event.target.source().union(event.target.target())));
    cy.on('mouseover', 'edge', event => showTip(event.target));
    cy.on('mouseout', 'edge', () => hideTip(false));
    cy.on('viewport', () => hideTip(true));
    const tip = document.getElementById('tip');
    tip.addEventListener('mouseenter', () => clearTimeout(tip.timer));
    tip.addEventListener('mouseleave', () => hideTip(false));
    document.getElementById('chart-back').addEventListener('click', closeChart);
    document.getElementById('details-chart').addEventListener('click', () => openChart(state.selected));
    document.getElementById('undo').addEventListener('click', () => stepTrail(-1));
    document.getElementById('redo').addEventListener('click', () => stepTrail(1));
    document.addEventListener('keydown', event => {
        const key = event.key.toLowerCase();
        if (event.key === 'Escape') {
            closeMenu();
            closeChart();
            hideWarning();
            closeChooser();
        } else if ((event.ctrlKey || event.metaKey) && (key === 'z' || key === 'y')) {
            event.preventDefault();
            stepTrail(key === 'y' || event.shiftKey ? 1 : -1);
        } else if (event.key === 'F4' && state.selected) {
            event.preventDefault();
            openSource();
        }
    });
    document.getElementById('view').addEventListener('change', event => showView(Number(event.target.value)));
    document.getElementById('confirm-ok').addEventListener('click', () => {
        const action = warned;
        hideWarning();
        action();
    });
    document.getElementById('confirm-cancel').addEventListener('click', () => hideWarning());
    document.getElementById('notice-close').addEventListener('click', () => hideNotice());
    document.getElementById('chooser-filter').addEventListener('input', () => renderChooser());
    document.getElementById('chooser-filter').addEventListener('keydown', event => {
        if (event.key === 'Enter') {
            event.preventDefault();
            applyChooser();
        }
    });
    document.getElementById('chooser-all').addEventListener('click', () => {
        chooserMatches().forEach(item => chooser.checked.add(item.id));
        renderChooser();
    });
    document.getElementById('chooser-none').addEventListener('click', () => {
        chooserMatches().forEach(item => chooser.checked.delete(item.id));
        renderChooser();
    });
    document.getElementById('chooser-ok').addEventListener('click', () => applyChooser());
    document.getElementById('chooser-cancel').addEventListener('click', () => closeChooser());
    document.getElementById('show-all').addEventListener('click', () => setPicking(false));
    document.getElementById('show-picked').addEventListener('click', () => setPicking(true));
    document.getElementById('pick-changes').addEventListener('click', () => pickChanges());
    document.getElementById('pick-clear').addEventListener('click', () => replacePicked(new Set(), [], FIT));
    document.getElementById('search').addEventListener('input', () => search());
    document.getElementById('search').addEventListener('keydown', event => searchKey(event));
    document.getElementById('search').addEventListener('blur', () => setTimeout(() => {
        document.getElementById('search-results').hidden = true;
    }, 200));
    document.getElementById('tests').addEventListener('change', event => {
        state.tests = event.target.checked;
        refilter();
    });
    document.getElementById('show-excluded').addEventListener('change', event => {
        state.showExcluded = event.target.checked;
        refilter();
    });
    document.getElementById('changes-excluded').addEventListener('click', () => {
        state.showExcluded = true;
        refilter();
    });
    document.getElementById('exclude-input').addEventListener('keydown', event => {
        const entry = event.target.value.trim();
        if (event.key === 'Enter' && entry) {
            event.preventDefault();
            event.target.value = '';
            if (!state.exclude.includes(entry)) {
                setExclude([...state.exclude, entry]);
            }
        }
    });
    document.getElementById('collapse').addEventListener('click', () => {
        state.expanded.clear();
        state.partial.clear();
        state.focus = null;
        autoExpand();
        render(FIT);
    });
    document.getElementById('fit').addEventListener('click', () => cy.fit(undefined, PADDING));

    window.archflowTheme = function (theme) {
        document.documentElement.dataset.theme = theme;
        cy.style(styles());
        if (chart.cy) {
            chart.cy.style(chartStyles());
        }
    };

    window.archflowMessage = function (text) {
        const message = document.getElementById('message');
        message.textContent = text || '';
        message.hidden = !text;
    };

    window.archflowElsewhere = function (file, project, projects) {
        showNotice(file + ' is not in ' + project + '. Show it in', projects.map(other => ({text: other, run: () => {
            hideNotice();
            window.archflowProject(other, true);
        }})));
    };

    window.archflowLoad = function (data) {
        window.archflowMessage(null);
        hideNotice();
        const compared = data.beforeCommit + ' ' + data.commit;
        if (data.beforeCommit && (!state.data || state.data.beforeCommit + ' ' + state.data.commit !== compared)) {
            state.pickChanges = true;
        }
        state.data = data;
        if (state.exclude === null) {
            state.exclude = data.exclude || [];
        }
        queries.waiting.clear();
        source = data.graphs ? embeddedSource(data) : hostSource(data.session);
        document.getElementById('title').textContent = data.title;
        document.getElementById('legend-diff').hidden = !data.beforeCommit;
        document.getElementById('legend-chart-diff').hidden = !data.beforeCommit;
        document.title = 'Archflow: ' + data.title;
        renderProjects();
        const select = document.getElementById('view');
        select.replaceChildren(...data.views.map((view, index) => new Option(VIEW_LABELS[view] || view, index)));
        const outline = data.views.indexOf('outline');
        select.value = String(Math.max(outline, 0));
        showView(Math.max(outline, 0));
    };

    window.archflowAnswer = function (id, result) {
        const resolve = queries.waiting.get(id);
        queries.waiting.delete(id);
        if (resolve) {
            resolve(result);
        }
    };

    window.archflowReveal = function (file, line, exact, following) {
        hideNotice();
        if (!state.graph || state.loading) {
            pendingReveal = [file, line, exact, following];
            return;
        }
        const ticket = ++state.reveals;
        source.locate(state.graph.view, file, line, exact).then(found => {
            if (ticket !== state.reveals || state.loading) {
                return;
            }
            const target = locate(found, exact);
            if (!target) {
                const excluded = found && [...found.nodes, ...found.files].find(id => state.excluded.has(id));
                if (excluded) {
                    showNotice(short(excluded) + ' is excluded.', [{text: 'Show excluded', run: () => {
                        hideNotice();
                        state.showExcluded = true;
                        refilter();
                        window.archflowReveal(file, line, exact, following);
                    }}]);
                }
                return;
            }
            const ends = [target.id, target.partner].filter(Boolean);
            const outside = state.picking && !ends.every(id => state.pickedShown.has(id));
            const caret = following && outside ? ends : null;
            const moved = state.picking && !sameIds(caret, state.caret);
            const missing = !following && outside;
            if (moved) {
                state.caret = caret;
                updateShown();
            }
            if (missing) {
                include(ends);
            }
            if (moved || missing || target.id !== state.selected || target.partner !== state.partner) {
                if (!following) {
                    closeChart();
                    record(target.id, target.partner, target.forced);
                }
                reveal(target.id, target.partner, target.forced, moved);
            }
            const note = document.getElementById('details-note');
            note.textContent = target.note || '';
            note.hidden = !target.note;
        });
    };

    function embeddedSource(data) {
        return {
            graph: view => Promise.resolve(data.graphs[view]),
            details: (view, id) => Promise.resolve(data.details[view][id] || {flow: [], chart: null}),
            sites: (view, edges) => Promise.resolve(edges.map(edge => data.sites[view][edgeKey(edge)] || [])),
            locate: () => Promise.resolve(null)
        };
    }

    function hostSource(session) {
        const ask = request => new Promise(resolve => {
            const id = ++queries.next;
            queries.waiting.set(id, resolve);
            window.archflowQuery(id, session, JSON.stringify(request));
        });
        return {
            graph: view => ask({type: 'graph', view}),
            details: (view, id) => ask({type: 'details', view, id}),
            sites: (view, edges) => ask({type: 'sites', view, edges: edges.map(({kind, from, to}) => ({kind, from, to}))}),
            locate: (view, file, line, exact) => ask({type: 'locate', view, file, line, exact})
        };
    }

    function edgeKey(edge) {
        return edge.kind + '|' + edge.from + '|' + edge.to;
    }

    function details(id) {
        const node = state.byId.get(id);
        if (!node || !node.chart) {
            return Promise.resolve({flow: [], chart: null});
        }
        if (!state.details.has(id)) {
            state.details.set(id, source.details(state.graph.view, id));
        }
        return state.details.get(id);
    }

    function sitesOf(edges) {
        const missing = edges.filter(edge => !state.sites.has(edgeKey(edge)));
        if (missing.length > 0) {
            const asked = source.sites(state.graph.view, missing);
            missing.forEach((edge, index) => state.sites.set(edgeKey(edge), asked.then(lists => lists[index])));
        }
        return Promise.all(edges.map(edge => state.sites.get(edgeKey(edge))));
    }

    function showView(index) {
        const token = ++state.loads;
        state.loading = true;
        document.getElementById('busy').hidden = false;
        source.graph(state.data.views[index]).then(graph => {
            if (token === state.loads) {
                state.loading = false;
                document.getElementById('busy').hidden = true;
                applyView(graph);
            }
        });
    }

    function applyView(graph) {
        state.graph = graph;
        state.details = new Map();
        state.sites = new Map();
        state.byId = new Map(graph.nodes.map(node => [node.id, node]));
        state.children = new Map();
        state.edgesOf = new Map();
        for (const node of graph.nodes) {
            const parent = parentOf(node.id);
            if (parent) {
                if (!state.children.has(parent)) {
                    state.children.set(parent, []);
                }
                state.children.get(parent).push(node.id);
            }
        }
        for (const edge of graph.edges) {
            [edge.from, edge.to].forEach(end => {
                if (!state.edgesOf.has(end)) {
                    state.edgesOf.set(end, []);
                }
                state.edgesOf.get(end).push(edge);
            });
        }
        state.kinds = new Set(DEFAULT_KINDS[graph.view] || EDGE_KINDS);
        hideNodes();
        renderExcluded();
        state.expanded = new Set([...state.expanded].filter(id => state.byId.has(id)));
        state.partial = new Map([...state.partial].filter(([box]) => state.expanded.has(box))
            .map(([box, chosen]) => [box, new Set([...chosen].filter(id => state.byId.has(id)))]));
        state.focus = state.expanded.has(state.focus) ? state.focus : null;
        state.picked = new Set([...state.picked].filter(id => state.byId.has(id)));
        state.caret = state.caret && state.caret.every(id => state.byId.has(id)) ? state.caret : null;
        renderKinds();
        renderChanges();
        const changed = state.pickChanges ? changedNodes() : new Set();
        state.pickChanges = false;
        if (changed.size > 0) {
            state.picking = true;
            state.picked = changed;
            changed.forEach(id => ancestors(id).forEach(ancestor => {
                state.expanded.add(ancestor);
                state.partial.delete(ancestor);
            }));
        }
        updateShown();
        if (state.expanded.size === 0) {
            autoExpand();
        }
        cy.elements().remove();
        render(FIT);
        select(state.byId.has(state.selected) ? state.selected : null, state.byId.has(state.partner) ? state.partner : null, state.change);
        const charted = chart.id && state.byId.get(chart.id);
        if (charted && charted.chart) {
            openChart(chart.id);
        } else {
            closeChart();
        }
        if (pendingReveal) {
            const [file, line, exact, following] = pendingReveal;
            pendingReveal = null;
            window.archflowReveal(file, line, exact, following);
        }
    }

    function parentOf(id) {
        if (isRest(id)) {
            return boxOfRest(id);
        }
        const node = state.byId.get(id);
        return node && node.parent && state.byId.has(node.parent) ? node.parent : null;
    }

    function isRest(id) {
        return typeof id === 'string' && id.endsWith(REST);
    }

    function restOf(box) {
        return box + REST;
    }

    function boxOfRest(id) {
        return id.substring(0, id.length - REST.length);
    }

    function hiddenChildren(box) {
        const chosen = state.partial.get(box);
        return chosen ? (state.children.get(box) || []).filter(child => isShown(child) && !chosen.has(child)) : [];
    }

    function openPath(ids) {
        for (const id of ids) {
            const chain = [...ancestors(id), id];
            for (let i = 0; i < chain.length - 1; i++) {
                const box = chain[i];
                const chosen = state.partial.get(box);
                if (!state.expanded.has(box)) {
                    state.expanded.add(box);
                    const others = (state.children.get(box) || []).filter(child => child !== chain[i + 1] && isShown(child)).length;
                    if (others >= PARTIAL_MIN) {
                        state.partial.set(box, new Set([chain[i + 1]]));
                    } else {
                        state.partial.delete(box);
                    }
                } else if (chosen) {
                    chosen.add(chain[i + 1]);
                }
            }
        }
    }

    function needsOpening(id) {
        const chain = [...ancestors(id), id];
        return chain.slice(0, -1).some((box, i) => !state.expanded.has(box) || (state.partial.has(box) && !state.partial.get(box).has(chain[i + 1])));
    }

    function labelOf(id) {
        return isRest(id) ? hiddenChildren(boxOfRest(id)).length + ' more in ' + label(state.byId.get(boxOfRest(id))) : label(state.byId.get(id));
    }

    function ancestors(id) {
        const chain = [];
        for (let current = parentOf(id); current; current = parentOf(current)) {
            chain.unshift(current);
        }
        return chain;
    }

    function representative(id) {
        const chain = [...ancestors(id), id];
        for (let i = 0; i < chain.length - 1; i++) {
            const box = chain[i];
            if (!state.expanded.has(box)) {
                return box;
            }
            const chosen = state.partial.get(box);
            if (chosen && !chosen.has(chain[i + 1])) {
                return restOf(box);
            }
        }
        return id;
    }

    function isVisible(id) {
        return representative(id) === id;
    }

    function contains(outer, inner) {
        return ancestors(inner).includes(outer);
    }

    function autoExpand() {
        let level = state.graph.nodes.filter(node => !parentOf(node.id) && isShown(node.id)).map(node => node.id);
        while (level.length === 1 && state.children.has(level[0])) {
            state.expanded.add(level[0]);
            level = state.children.get(level[0]).filter(isShown);
        }
    }

    function hideNodes() {
        state.hidden = new Set();
        state.excluded = new Set();
        state.excludeUsed = new Set();
        state.calm = new Set();
        const matches = excludeMatcher();
        const visit = (id, inherited) => {
            const excluded = matches(id) || inherited;
            const children = state.children.get(id) || [];
            const hiddenChildren = children.map(child => visit(child, excluded));
            const hidden = excluded || (!state.tests && state.byId.get(id).test) || (children.length > 0 && hiddenChildren.every(Boolean));
            if (hidden) {
                state.hidden.add(id);
                if (excluded || children.some(child => state.excluded.has(child))) {
                    state.excluded.add(id);
                }
            }
            return hidden;
        };
        state.graph.nodes.filter(node => !parentOf(node.id)).forEach(node => visit(node.id, false));
        if (state.hidden.size === 0) {
            return;
        }
        const reasons = new Set();
        state.graph.nodes.filter(node => node.change && node.change !== 'inside' && available(node.id))
            .forEach(node => ancestors(node.id).forEach(ancestor => reasons.add(ancestor)));
        state.graph.edges.filter(edge => edge.change && availableEdge(edge))
            .forEach(edge => [edge.from, ...ancestors(edge.from)].forEach(id => reasons.add(id)));
        state.graph.nodes.filter(node => node.change === 'inside' && !reasons.has(node.id)).forEach(node => state.calm.add(node.id));
    }

    function excludeMatcher() {
        if (state.showExcluded || state.exclude.length === 0) {
            return () => false;
        }
        const exact = new Set(state.exclude.filter(entry => !entry.includes('*')));
        const prefixes = [...exact].filter(entry => !state.byId.has(entry));
        const patterns = state.exclude.filter(entry => entry.includes('*'))
            .map(entry => ({entry, pattern: new RegExp('^' + entry.split('*').map(part => part.replace(/[.+?^${}()|[\]\\]/g, '\\$&')).join('.*') + '$')}));
        return id => {
            const entry = exact.has(id) ? id
                : prefixes.find(prefix => id.startsWith(prefix + '.') || id.startsWith(prefix + '/'))
                || (patterns.find(({pattern}) => pattern.test(id)) || {}).entry;
            if (entry) {
                state.excludeUsed.add(entry);
            }
            return Boolean(entry);
        };
    }

    function refilter() {
        hideNodes();
        renderExcluded();
        renderChanges();
        updateShown();
        render();
        select(available(state.selected) ? state.selected : null, available(state.partner) ? state.partner : null, state.change);
    }

    function setExclude(exclude) {
        state.exclude = exclude;
        if (typeof window.archflowExclude === 'function') {
            window.archflowExclude(exclude);
        }
        refilter();
    }

    function exclude(id) {
        const before = state.exclude;
        setExclude([...before, id]);
        showNotice('Excluded ' + id + '.', [{text: 'Undo', run: () => {
            hideNotice();
            setExclude(before);
        }}]);
    }

    function renderExcluded() {
        document.getElementById('show-excluded').checked = state.showExcluded;
        document.getElementById('excluded-count').textContent = state.exclude.length === 0 ? ''
            : '(' + state.exclude.length + (state.showExcluded ? ', shown' : '') + ')';
        document.getElementById('excluded-list').replaceChildren(...state.exclude.map(entry => {
            const text = document.createElement('span');
            text.textContent = entry;
            const remove = document.createElement('button');
            remove.type = 'button';
            remove.textContent = '×';
            remove.title = 'Show it again';
            remove.addEventListener('click', () => setExclude(state.exclude.filter(other => other !== entry)));
            const item = document.createElement('li');
            const unused = !state.showExcluded && !state.excludeUsed.has(entry);
            item.classList.toggle('unused', unused);
            item.title = unused ? 'Matches no node of this view' : '';
            item.append(text, remove);
            return item;
        }));
    }

    function available(id) {
        return !state.hidden.has(id);
    }

    function availableEdge(edge) {
        return available(edge.from) && available(edge.to);
    }

    function changeOf(node) {
        return state.calm.has(node.id) ? null : node.change;
    }

    function changes() {
        return state.graph.changes.filter(change => available(change.target) && (!change.to || available(change.to)));
    }

    function commonPackage() {
        let common = null;
        let level = state.graph.nodes.filter(node => !parentOf(node.id));
        while (level.length === 1 && level[0].kind === 'package') {
            common = level[0].id;
            level = (state.children.get(common) || []).map(id => state.byId.get(id));
        }
        return common;
    }

    function short(text) {
        const common = commonPackage();
        return common ? text.split(common + '.').join('').split(common + '/').join('') : text;
    }

    function toggle(id) {
        if (!state.children.has(id)) {
            return;
        }
        state.partial.delete(id);
        if (state.expanded.has(id)) {
            state.expanded.delete(id);
            state.focus = state.focus && (state.focus === id || contains(id, state.focus)) ? parentOf(id) : state.focus;
        } else {
            state.expanded.add(id);
            state.focus = id;
        }
        render({anchor: id});
    }

    function panOnDrag(view) {
        let start = null;
        let last = null;
        let moved = false;
        view.on('tapstart', 'node, edge', event => {
            start = {...event.renderedPosition};
            last = start;
            moved = false;
        });
        view.on('tapdrag', event => {
            if (last) {
                const position = event.renderedPosition;
                view.panBy({x: position.x - last.x, y: position.y - last.y});
                last = {...position};
                moved = moved || Math.hypot(position.x - start.x, position.y - start.y) > TAP_DISTANCE;
            }
        });
        view.on('tapend', () => {
            last = null;
        });
        return {moved: () => moved};
    }

    function pick(element) {
        const id = element.isEdge() ? element.source().id() : element.id();
        const partner = element.isEdge() ? element.target().id() : null;
        record(id, partner, false);
        select(id, partner, false);
    }

    function changedNodes() {
        const found = new Set();
        state.graph.nodes.filter(node => node.change && node.change !== 'inside' && available(node.id)).forEach(node => found.add(node.id));
        state.graph.edges.filter(edge => edge.change && state.kinds.has(edge.kind) && availableEdge(edge)).forEach(edge => {
            found.add(edge.from);
            found.add(edge.to);
        });
        return found;
    }

    function updateShown() {
        renderShow();
        if (!state.picking) {
            state.shown = null;
            document.getElementById('empty').hidden = true;
            return;
        }
        const shown = new Set();
        const add = id => {
            if (!shown.has(id) && available(id)) {
                shown.add(id);
                (state.children.get(id) || []).forEach(add);
            }
        };
        const addWithAncestors = id => {
            if (available(id)) {
                add(id);
                ancestors(id).forEach(ancestor => shown.add(ancestor));
            }
        };
        state.picked.forEach(addWithAncestors);
        state.pickedShown = new Set(shown);
        (state.caret || []).forEach(addWithAncestors);
        state.shown = shown;
        document.getElementById('empty').hidden = shown.size > 0;
    }

    function renderShow() {
        document.getElementById('show-all').classList.toggle('on', !state.picking);
        document.getElementById('show-picked').classList.toggle('on', state.picking);
        const changes = document.getElementById('pick-changes');
        changes.hidden = !state.data || !state.data.beforeCommit;
        changes.disabled = !state.graph || changedNodes().size === 0;
    }

    function setPicking(picking) {
        if (picking !== state.picking) {
            state.picking = picking;
            updateShown();
            record(state.selected, state.partner, state.change);
            render(FIT);
        }
    }

    function pickChanges() {
        const changed = changedNodes();
        replacePicked(changed, [...changed], FIT);
    }

    function replacePicked(picked, open, keep) {
        state.caret = null;
        changePicked(picked, open, keep);
    }

    function sameIds(one, other) {
        return (one || []).join('\n') === (other || []).join('\n');
    }

    function include(ids) {
        ids.forEach(id => state.picked.add(id));
        updateShown();
    }

    function changePicked(picked, open, keep) {
        state.picking = true;
        state.picked = picked;
        updateShown();
        openPath(open);
        if (state.selected && !isShown(state.selected)) {
            state.selected = null;
            state.partner = null;
        }
        if (state.partner && !isShown(state.partner)) {
            state.partner = null;
        }
        record(state.selected, state.partner, state.change);
        render(keep);
        select(state.selected, state.partner, state.change);
    }

    function neighbours(id, incoming) {
        const inside = new Set();
        const visit = node => {
            inside.add(node);
            (state.children.get(node) || []).filter(isShown).forEach(visit);
        };
        visit(id);
        const found = new Set();
        for (const node of inside) {
            for (const edge of state.edgesOf.get(node) || []) {
                const near = incoming ? edge.to : edge.from;
                const far = incoming ? edge.from : edge.to;
                if (near === node && !inside.has(far) && state.kinds.has(edge.kind) && availableEdge(edge)) {
                    found.add(far);
                }
            }
        }
        return [...found].filter(other => !state.picking || !isShown(other));
    }

    function directions() {
        if (!state.kinds.has('dependency')) {
            return ['callers', 'callees'];
        }
        return state.kinds.size === 1 ? ['users', 'used'] : ['incoming', 'outgoing'];
    }

    function nodeActions(id) {
        const [incoming, outgoing] = directions();
        const callers = neighbours(id, true);
        const callees = neighbours(id, false);
        const actions = [
            {text: 'Show only this', enabled: true, run: () => replacePicked(new Set([id]), [id], {center: [id]})},
            neighbourAction(id, 'Add ' + incoming, callers),
            neighbourAction(id, 'Add ' + outgoing, callees)
        ];
        if (state.picking) {
            actions.push({text: 'Remove', enabled: true, run: () => removePicked(id)});
        }
        return actions;
    }

    function neighbourAction(id, verb, ids) {
        if (ids.length <= 1) {
            return {text: verb + ' (' + ids.length + ')', enabled: ids.length > 0, run: () => addNeighbours(id, ids)};
        }
        return {text: verb + ' (' + ids.length + ')…', enabled: true,
            run: () => choose(verb + ' of ' + label(state.byId.get(id)), ids, new Set(ids), 'Add', chosen => addNeighbours(id, chosen))};
    }

    function hiddenNeighbours(id) {
        if (!state.picking) {
            return '';
        }
        const callers = neighbours(id, true).length;
        const callees = neighbours(id, false).length;
        return (callers > 0 ? ' ←' + callers : '') + (callees > 0 ? ' →' + callees : '');
    }

    function edgeActions() {
        const edges = pickedEdges();
        const ends = new Set(edges.flatMap(edge => [edge.from, edge.to]));
        const text = edges.length === 1 ? 'Show only this edge' : 'Show only these ' + edges.length + ' edges';
        return [{text, enabled: edges.length > 0, run: () => replacePicked(ends, [], {center: [state.selected, state.partner]})}];
    }

    function actionButtons(actions) {
        return actions.map(action => {
            const button = document.createElement('button');
            button.type = 'button';
            button.textContent = action.text;
            button.disabled = !action.enabled;
            button.addEventListener('click', action.run);
            return button;
        });
    }

    function addNeighbours(id, ids) {
        const picked = state.picking ? new Set(state.picked) : new Set([id]);
        if (state.picking && !state.pickedShown.has(id)) {
            picked.add(id);
        }
        ids.forEach(other => picked.add(other));
        changePicked(picked, state.picking ? [] : [id], {anchor: id});
    }

    function removePicked(id) {
        if (state.caret && state.caret.some(end => end === id || contains(id, end))) {
            state.caret = null;
        }
        const picked = new Set([...state.picked].filter(member => member !== id && !contains(id, member)));
        const chain = [...ancestors(id), id];
        const holder = chain.findIndex(node => picked.has(node));
        if (holder >= 0) {
            picked.delete(chain[holder]);
            for (let i = holder; i < chain.length - 1; i++) {
                (state.children.get(chain[i]) || []).filter(child => child !== chain[i + 1]).forEach(child => picked.add(child));
            }
        }
        changePicked(picked, [], {});
    }

    function isShown(id) {
        return available(id) && (!state.shown || state.shown.has(id));
    }

    function warn(text, action) {
        warned = action;
        document.getElementById('confirm-text').textContent = text;
        document.getElementById('confirm').hidden = false;
        document.getElementById('confirm-ok').focus();
    }

    function hideWarning() {
        warned = null;
        document.getElementById('confirm').hidden = true;
    }

    function showNotice(text, actions) {
        document.getElementById('notice-text').textContent = text;
        document.getElementById('notice-actions').replaceChildren(...actionButtons(actions.map(action => ({...action, enabled: true}))));
        document.getElementById('notice').hidden = false;
    }

    function hideNotice() {
        document.getElementById('notice').hidden = true;
    }

    function openRest(box) {
        choose('Show in ' + label(state.byId.get(box)), hiddenChildren(box), new Set(), 'Show', chosen => {
            const shown = state.partial.get(box);
            if (shown) {
                chosen.forEach(id => shown.add(id));
                if (hiddenChildren(box).length === 0) {
                    state.partial.delete(box);
                }
            }
            render({anchor: box});
        });
    }

    function showAllInside(box) {
        state.partial.delete(box);
        render({anchor: box});
    }

    function choose(title, ids, checked, verb, apply) {
        chooser.items = ids.map(id => ({id, name: label(state.byId.get(id)), place: short(parentOf(id) || '')}))
            .sort((one, other) => one.place.localeCompare(other.place) || one.name.localeCompare(other.name));
        chooser.checked = new Set(checked);
        chooser.verb = verb;
        chooser.apply = apply;
        document.getElementById('chooser-title').textContent = title;
        const filter = document.getElementById('chooser-filter');
        filter.value = '';
        document.getElementById('chooser').hidden = false;
        renderChooser();
        filter.focus();
    }

    function chooserMatches() {
        const text = document.getElementById('chooser-filter').value.trim().toLowerCase();
        return text ? chooser.items.filter(item => (item.name + ' ' + item.place).toLowerCase().includes(text)) : chooser.items;
    }

    function renderChooser() {
        const matches = chooserMatches();
        const rows = matches.slice(0, CHOOSER_ROWS).map(item => {
            const box = document.createElement('input');
            box.type = 'checkbox';
            box.checked = chooser.checked.has(item.id);
            box.addEventListener('change', () => {
                if (box.checked) {
                    chooser.checked.add(item.id);
                } else {
                    chooser.checked.delete(item.id);
                }
                renderChooserCount();
            });
            const place = document.createElement('span');
            place.className = 'path';
            place.textContent = item.place;
            const row = document.createElement('label');
            row.append(box, ' ' + item.name, place);
            row.title = short(item.id);
            const entry = document.createElement('li');
            entry.append(row);
            return entry;
        });
        if (matches.length > CHOOSER_ROWS) {
            const more = document.createElement('li');
            more.className = 'more';
            more.textContent = (matches.length - CHOOSER_ROWS) + ' more match; filter to see them (All and None take them too)';
            rows.push(more);
        }
        document.getElementById('chooser-list').replaceChildren(...rows);
        renderChooserCount();
    }

    function renderChooserCount() {
        const count = chooser.checked.size;
        document.getElementById('chooser-count').textContent = count + ' of ' + chooser.items.length + ' chosen';
        const ok = document.getElementById('chooser-ok');
        ok.textContent = chooser.verb + ' ' + count;
        ok.disabled = count === 0;
    }

    function applyChooser() {
        if (document.getElementById('chooser').hidden || chooser.checked.size === 0) {
            return;
        }
        const chosen = chooser.items.filter(item => chooser.checked.has(item.id)).map(item => item.id);
        const apply = chooser.apply;
        closeChooser();
        apply(chosen);
    }

    function closeChooser() {
        document.getElementById('chooser').hidden = true;
        chooser.items = [];
        chooser.checked = new Set();
        chooser.apply = null;
    }

    function renderProjects() {
        const box = document.getElementById('projects');
        const projects = state.data.projects;
        box.replaceChildren();
        box.hidden = !projects || (!projects.previous && projects.others.length === 0);
        if (box.hidden) {
            return;
        }
        if (projects.previous) {
            const line = document.createElement('div');
            line.textContent = projects.previous + ' reads none of the changed files, so ' + projects.current + ' is shown.';
            box.append(line);
        }
        if (projects.others.length > 0) {
            const line = document.createElement('div');
            line.append('Also changed in ');
            projects.others.forEach((other, index) => {
                line.append(index > 0 ? ', ' : '', projectLink(other.project), ' (' + other.files + (other.files === 1 ? ' file)' : ' files)'));
            });
            box.append(line);
        }
    }

    function projectLink(project) {
        if (typeof window.archflowProject !== 'function') {
            return project;
        }
        const link = document.createElement('a');
        link.textContent = project;
        link.title = 'Show the changes in ' + project;
        link.addEventListener('click', () => window.archflowProject(project, false));
        return link;
    }

    function pickedEdges() {
        return state.graph.edges.filter(edge => (state.kinds.has(edge.kind) || isPicked(edge)) && isShown(edge.from) && isShown(edge.to)
            && representative(edge.from) === state.selected && representative(edge.to) === state.partner);
    }

    function places() {
        if (!state.partner) {
            const node = state.byId.get(state.selected);
            return Promise.resolve(node && node.file ? [declaration(node)] : []);
        }
        const edges = listedEdges(pickedEdges());
        return sitesOf(edges).then(lists => {
            const seen = new Set();
            return edges.flatMap((edge, index) => lists[index].map(site => ({...site, commit: commitOfEdge(edge), change: edge.change})))
                .filter(place => !seen.has(place.file + ':' + place.line) && seen.add(place.file + ':' + place.line));
        });
    }

    function declaration(node) {
        return nodePlace(node, node.line, {kind: node.kind, text: ''});
    }

    function nodePlace(node, line, extra) {
        return {...extra, file: node.file, line, commit: commitOf(node.id), change: changeOf(node)};
    }

    function canOpen() {
        return typeof window.archflowOpen === 'function';
    }

    function showsDiff(place) {
        return Boolean(place.change) && typeof window.archflowDiff === 'function' && Boolean(state.data.beforeCommit);
    }

    function openSource(plain = false) {
        places().then(found => {
            if (canOpen() && found.length === 1) {
                open(found[0], plain);
            }
        });
    }

    function open(place, plain = false) {
        if (!plain && showsDiff(place)) {
            window.archflowDiff(place.file, place.line, state.data.beforeCommit, state.data.commit || null, place.change === 'removed');
        } else {
            window.archflowOpen(place.file, place.line, place.commit);
        }
    }

    function renderSource(ticket) {
        const button = document.getElementById('source');
        button.hidden = !canOpen();
        button.disabled = true;
        places().then(found => {
            if (ticket !== state.ticket) {
                return;
            }
            button.disabled = found.length !== 1;
            if (found.length > 1) {
                button.title = 'Several places, pick one in the details or by right click';
            } else if (found.length === 1 && showsDiff(found[0])) {
                button.title = 'Show the changes in the editor (Ctrl+click or F4)';
            } else {
                button.title = 'Open in the editor (Ctrl+click or F4)';
            }
        });
    }

    function openMenu(element, position) {
        if (element.isNode()) {
            const node = state.byId.get(element.id());
            const items = [];
            if (node.file && showsDiff(declaration(node))) {
                items.push(menuItem('Show changes', () => openSource(), canOpen()));
            }
            items.push(menuItem('Open source', () => openSource(true), canOpen() && Boolean(node.file)));
            if (node.chart) {
                items.push(menuItem('Flowchart', () => openChart(node.id), true));
            }
            if (state.children.has(node.id)) {
                items.push(menuItem(state.expanded.has(node.id) ? 'Collapse' : 'Expand', () => toggle(node.id), true));
            }
            if (hiddenChildren(node.id).length > 0) {
                items.push(menuItem('Show all inside (' + hiddenChildren(node.id).length + ' more)', () => showAllInside(node.id), true));
            }
            items.push(separator());
            nodeActions(node.id).forEach(action => items.push(menuItem(action.text, action.run, action.enabled)));
            items.push(separator());
            const excludeItem = menuItem('Exclude ' + label(node), () => exclude(node.id), !state.showExcluded);
            excludeItem.title = state.showExcluded ? 'Excluded nodes are shown; untick Show excluded first' : 'Hide ' + node.id + ' and everything in it';
            items.push(excludeItem);
            showMenu(items, position);
            return;
        }
        const ticket = state.ticket;
        places().then(found => {
            if (ticket !== state.ticket) {
                return;
            }
            const items = found.slice(0, MENU_PLACES).map(place => menuItem(fileName(place.file) + ':' + place.line + '  ' + siteLabel(place),
                () => open(place), canOpen()));
            if (found.length > MENU_PLACES) {
                items.push(menuItem('… ' + (found.length - MENU_PLACES) + ' more in the details', null, false));
            }
            if (items.length > 0) {
                items.push(separator());
            }
            edgeActions().forEach(action => items.push(menuItem(action.text, action.run, action.enabled)));
            showMenu(items, position);
        });
    }

    function showMenu(items, position) {
        const menu = document.getElementById('menu');
        if (items.length === 0) {
            return;
        }
        menu.replaceChildren(...items);
        menu.hidden = false;
        const stage = document.getElementById('stage');
        menu.style.left = Math.min(position.x, stage.clientWidth - menu.offsetWidth - PADDING) + 'px';
        menu.style.top = Math.min(position.y, stage.clientHeight - menu.offsetHeight - PADDING) + 'px';
    }

    function menuItem(text, action, enabled) {
        const button = document.createElement('button');
        button.type = 'button';
        button.textContent = text;
        button.disabled = !enabled;
        button.addEventListener('click', () => {
            closeMenu();
            action();
        });
        return button;
    }

    function separator() {
        return document.createElement('hr');
    }

    function siteLabel(site) {
        return (site.kind + ' ' + short(site.text)).trim();
    }

    function fileName(file) {
        return file.substring(file.lastIndexOf('/') + 1);
    }

    function closeMenu() {
        pendingMenu = null;
        document.getElementById('menu').hidden = true;
    }

    function showTip(edge) {
        clearTimeout(tip.timer);
        cy.elements('.hover').removeClass('hover');
        edge.union(edge.source()).union(edge.target()).addClass('hover');
        const end = node => {
            const id = node.id();
            const link = document.createElement('a');
            link.textContent = labelOf(id);
            link.title = isRest(id) ? 'Choose which to show' : short(id);
            link.addEventListener('click', () => {
                hideTip(true);
                if (isRest(id)) {
                    openRest(boxOfRest(id));
                } else {
                    go(id, null, false);
                }
            });
            return link;
        };
        const count = edge.data('count');
        tip.replaceChildren(end(edge.source()), ' → ', end(edge.target()),
            ' · ' + count + ' ' + edge.data('kind') + (count === 1 ? '' : (edge.data('kind') === 'dependency' ? ' edges' : 's')));
        tip.hidden = false;
        const middle = edge.renderedMidpoint();
        const stage = document.getElementById('stage');
        tip.style.left = Math.max(PADDING, Math.min(middle.x + 12, stage.clientWidth - tip.offsetWidth - PADDING)) + 'px';
        tip.style.top = Math.max(PADDING, Math.min(middle.y + 12, stage.clientHeight - tip.offsetHeight - PADDING)) + 'px';
    }

    function hideTip(now) {
        clearTimeout(tip.timer);
        const hide = () => {
            tip.hidden = true;
            cy.elements('.hover').removeClass('hover');
        };
        if (now) {
            hide();
        } else {
            tip.timer = setTimeout(hide, TIP_DELAY);
        }
    }

    function search() {
        const list = document.getElementById('search-results');
        const text = document.getElementById('search').value.trim().toLowerCase();
        found.items = [];
        found.active = -1;
        if (!text || !state.graph) {
            list.hidden = true;
            return;
        }
        const scored = [];
        for (const node of state.graph.nodes) {
            if (available(node.id)) {
                const name = label(node).toLowerCase();
                const score = name === text ? 0 : name.startsWith(text) ? 1 : name.includes(text) ? 2 : node.id.toLowerCase().includes(text) ? 3 : -1;
                if (score >= 0) {
                    scored.push({node, score, length: name.length});
                }
            }
        }
        scored.sort((a, b) => a.score - b.score || a.length - b.length);
        found.items = scored.slice(0, SEARCH_RESULTS).map(entry => entry.node);
        found.active = found.items.length > 0 ? 0 : -1;
        const items = found.items.map(node => {
            const item = document.createElement('li');
            const path = document.createElement('span');
            path.className = 'path';
            path.textContent = node.kind + ' ' + short(node.id);
            item.append(label(node), path);
            item.addEventListener('mousedown', event => {
                event.preventDefault();
                chooseFound(node.id);
            });
            return item;
        });
        if (scored.length > SEARCH_RESULTS) {
            const more = document.createElement('li');
            more.className = 'path';
            more.textContent = '… ' + (scored.length - SEARCH_RESULTS) + ' more, type more of the name';
            items.push(more);
        }
        if (items.length === 0) {
            const none = document.createElement('li');
            none.className = 'path';
            none.textContent = 'No node found';
            items.push(none);
        }
        list.replaceChildren(...items);
        list.hidden = false;
        markFound();
    }

    function markFound() {
        [...document.getElementById('search-results').children].forEach((item, index) => item.classList.toggle('active', index === found.active));
    }

    function searchKey(event) {
        if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
            event.preventDefault();
            const step = event.key === 'ArrowDown' ? 1 : -1;
            found.active = Math.max(0, Math.min(found.items.length - 1, found.active + step));
            markFound();
        } else if (event.key === 'Enter' && found.active >= 0) {
            event.preventDefault();
            chooseFound(found.items[found.active].id);
        } else if (event.key === 'Escape') {
            document.getElementById('search-results').hidden = true;
        }
    }

    function chooseFound(id) {
        document.getElementById('search-results').hidden = true;
        if (state.picking && !isShown(id)) {
            include([id]);
        }
        closeChart();
        go(id, null, false);
    }

    function locate(found, exact) {
        if (!found) {
            return null;
        }
        const edges = found.edges.filter(availableEdge);
        const edge = edges.find(candidate => state.kinds.has(candidate.kind)) || edges[0];
        if (edge) {
            return {id: edge.from, partner: edge.to, forced: !state.kinds.has(edge.kind), note: null};
        }
        const node = found.nodes.find(available);
        if (node) {
            const note = found.elsewhere && found.elsewhere !== node ? short(found.elsewhere) + ' is not in this view, All functions shows it.' : null;
            return {id: node, partner: null, forced: false, note};
        }
        const type = found.files.find(available);
        const note = exact ? null : 'The file in the editor differs from the shown commit, so only its type is selected.';
        return type ? {id: type, partner: null, forced: false, note} : null;
    }

    function go(id, partner, change) {
        record(id, partner, change);
        reveal(id, partner, change);
    }

    function reveal(id, partner, change, force) {
        const ends = [id, partner].filter(Boolean);
        state.selected = id;
        state.partner = partner;
        state.change = change;
        const closed = ends.some(needsOpening);
        const missing = ends.some(end => cy.getElementById(end).empty());
        if (closed || change || missing || force) {
            openPath(ends);
            state.focus = parentOf(id);
            render({center: ends});
        } else {
            zoomTo(ends.reduce((collection, end) => collection.union(cy.getElementById(end)), cy.collection()));
        }
        select(id, partner, change);
    }

    function isPicked(edge) {
        return state.change && state.partner !== null && edge.from === state.selected && edge.to === state.partner;
    }

    function record(id, partner, change) {
        const current = trail.entries[trail.index];
        if (current && current.id === id && current.partner === partner && current.change === change && sameShow(current)) {
            return;
        }
        trail.entries.splice(trail.index + 1);
        trail.entries.push({id, partner, change, picking: state.picking, picked: [...state.picked]});
        if (trail.entries.length > TRAIL_LENGTH) {
            trail.entries.shift();
        }
        trail.index = trail.entries.length - 1;
        renderTrail();
    }

    function sameShow(entry) {
        return entry.picking === state.picking && entry.picked.length === state.picked.size && entry.picked.every(id => state.picked.has(id));
    }

    function stepTrail(delta) {
        const entry = trail.entries[trail.index + delta];
        if (!entry) {
            return;
        }
        trail.index += delta;
        renderTrail();
        if (sameShow(entry)) {
            if (state.byId.has(entry.id)) {
                reveal(entry.id, state.byId.has(entry.partner) ? entry.partner : null, entry.change);
            }
            return;
        }
        state.picking = entry.picking;
        state.picked = new Set(entry.picked.filter(id => state.byId.has(id)));
        updateShown();
        const ends = [entry.id, entry.partner].filter(id => id && state.byId.has(id) && isShown(id));
        openPath(ends);
        render(ends.length > 0 ? {center: ends} : FIT);
        select(ends[0] || null, ends[1] || null, entry.change);
    }

    function renderTrail() {
        document.getElementById('undo').disabled = trail.index <= 0;
        document.getElementById('redo').disabled = trail.index >= trail.entries.length - 1;
    }

    function cheapStyleCache() {
        const clear = element => {
            element._private.styleCache = null;
        };
        // Cytoscape clears it for every descendant and parent per applied property: minutes for thousands of boxes.
        Object.getPrototypeOf(cy.collection()).dirtyStyleCache = function () {
            this.forEach(element => {
                clear(element);
                if (element.isNode()) {
                    element.connectedEdges().forEach(clear);
                }
            });
            return this;
        };
    }

    function startElkWorker() {
        const source = document.getElementById('elk-source');
        const api = Object.getPrototypeOf(ELK.prototype);
        const direct = api.layout;
        const worker = {elk: null, busy: false, ready: false, bypass: false};
        if (!source || typeof Worker !== 'function') {
            return worker;
        }
        // elk.bundled.js installs its worker message handler only once an ELK is constructed inside the worker.
        const url = URL.createObjectURL(new Blob([source.textContent, ';new ELK();'], {type: 'text/javascript'}));
        const create = () => {
            const elk = new ELK({workerFactory: () => new Worker(url)});
            elk.layout = direct.bind(elk);
            return elk;
        };
        api.layout = function (graph, options) {
            if (worker.bypass || !worker.ready) {
                return direct.call(this, graph, options);
            }
            if (worker.busy) {
                worker.elk.terminateWorker();
                worker.elk = create();
            }
            const elk = worker.elk;
            worker.busy = true;
            const plain = JSON.parse(JSON.stringify(graph, (key, value) => key === '_cyEle' ? undefined : value));
            return elk.layout(plain, options).then(result => {
                copyLayout(graph, result);
                return graph;
            }).finally(() => {
                if (worker.elk === elk) {
                    worker.busy = false;
                }
            });
        };
        try {
            worker.elk = create();
            worker.elk.layout({id: 'probe', children: []}).then(() => {
                worker.ready = true;
            });
        } catch (error) {
            worker.elk = null;
        }
        return worker;
    }

    function copyLayout(target, result) {
        for (const [key, value] of Object.entries(result)) {
            if ((key === 'children' || key === 'edges') && Array.isArray(target[key])) {
                value.forEach((item, index) => copyLayout(target[key][index], item));
            } else {
                target[key] = value;
            }
        }
    }

    function runDirect(layout) {
        elkWorker.bypass = true;
        try {
            layout.run();
        } finally {
            elkWorker.bypass = false;
        }
    }

    function render(keep, confirmed) {
        hideWarning();
        const count = state.graph.nodes.filter(node => isShown(node.id) && isVisible(node.id)).length;
        if (count > OPEN_LIMIT && cy.nodes().length <= OPEN_LIMIT && confirmed !== true) {
            warn('This view shows ' + count + ' nodes, the layout may take a while.', () => render(keep, true));
            return;
        }
        const anchor = keep && keep.anchor ? cy.getElementById(keep.anchor) : cy.collection();
        const before = anchor.nonempty() ? anchor.renderedPosition() : null;
        const previous = new Map(cy.nodes().map(node => [node.id(), {...node.position()}]));
        const elements = new Map();
        for (const node of state.graph.nodes) {
            if (isShown(node.id) && isVisible(node.id)) {
                const children = (state.children.get(node.id) || []).filter(isShown);
                const collapsed = children.length > 0 && !state.expanded.has(node.id);
                const classes = [node.kind, changeOf(node)].filter(Boolean).join(' ');
                const opened = children.length > 0 && !collapsed;
                const text = label(node) + (collapsed ? ' [' + children.length + ']' : '') + (opened ? '' : hiddenNeighbours(node.id));
                const size = node.kind === 'method' ? FONT.method : FONT.other;
                const from = [node.id, ...ancestors(node.id).reverse()].find(id => previous.has(id));
                elements.set(node.id, {group: 'nodes', classes, position: from ? {...previous.get(from)} : {x: 0, y: 0},
                    data: {id: node.id, label: text, parent: parentOf(node.id) || undefined, width: textWidth(text, size) + 12, height: size * 1.3 + 12}});
                const hidden = opened ? hiddenChildren(node.id).length : 0;
                if (hidden > 0) {
                    const rest = restOf(node.id);
                    const restText = hidden + ' more';
                    const at = previous.get(rest) || previous.get(node.id);
                    elements.set(rest, {group: 'nodes', classes: 'rest', position: at ? {...at} : {x: 0, y: 0},
                        data: {id: rest, label: restText, parent: node.id, width: textWidth(restText, FONT.other) + 16, height: FONT.other * 1.3 + 12}});
                }
            }
        }
        const edges = new Map();
        for (const edge of state.graph.edges) {
            if ((!state.kinds.has(edge.kind) && !isPicked(edge)) || !isShown(edge.from) || !isShown(edge.to)) {
                continue;
            }
            const source = representative(edge.from);
            const target = representative(edge.to);
            if (source === target || contains(source, target) || contains(target, source)) {
                continue;
            }
            const key = edge.kind + '|' + source + '|' + target;
            if (!edges.has(key)) {
                edges.set(key, {kind: edge.kind, source, target, changes: new Set(), count: 0});
            }
            const entry = edges.get(key);
            entry.count++;
            entry.changes.add(edge.change || 'same');
        }
        for (const [key, edge] of edges) {
            elements.set(key, {group: 'edges', data: {id: key, kind: edge.kind, source: edge.source, target: edge.target, count: edge.count, width: Math.min(1 + Math.log2(edge.count), 5)},
                classes: [edge.kind, edgeChange(edge.changes), inFocus(edge) ? null : 'background'].filter(Boolean).join(' ')});
        }
        update(elements);
        const layout = cy.layout({
            name: 'elk', nodeDimensionsIncludeLabels: false, fit: false, animate: false, useElkEdgeGeometry: true, elkEdgeRadius: 6,
            nodeLayoutOptions: node => node.isParent() ? {'elk.padding': BOX_PADDING} : undefined,
            elk: {
                'algorithm': 'layered',
                'elk.direction': 'RIGHT',
                'elk.hierarchyHandling': 'INCLUDE_CHILDREN',
                'elk.edgeRouting': 'ORTHOGONAL',
                'elk.layered.spacing.nodeNodeBetweenLayers': 50,
                'elk.spacing.nodeNode': 20
            }
        });
        const current = ++layouts;
        document.getElementById('busy').hidden = false;
        layout.one('layoutstop', () => {
            const menu = current === layouts ? pendingMenu : null;
            if (current === layouts) {
                document.getElementById('busy').hidden = true;
                pendingMenu = null;
            }
            keepViewport(keep, before);
            const element = menu ? cy.getElementById(menu) : cy.collection();
            if (element.nonempty()) {
                openMenu(element, element.isNode() ? element.renderedPosition() : element.renderedMidpoint());
            }
        });
        layout.run();
        highlightSelected();
    }

    function update(elements) {
        cy.batch(() => {
            cy.elements().filter(element => !elements.has(element.id())).remove();
            const added = [];
            for (const [id, json] of elements) {
                const element = cy.getElementById(id);
                if (element.empty()) {
                    added.push(json);
                    continue;
                }
                if (element.data('label') !== json.data.label || element.data('width') !== json.data.width) {
                    element.data({label: json.data.label, width: json.data.width, height: json.data.height});
                }
                if (element.classes().join(' ') !== json.classes) {
                    element.classes(json.classes);
                }
            }
            cy.add(added);
        });
    }

    function highlightSelected() {
        const node = elementOf(state.selected);
        const partner = elementOf(state.partner);
        if (node.empty()) {
            return;
        }
        const edges = partner.nonempty() ? node.edgesTo(partner) : node.connectedEdges();
        node.union(partner).addClass('chosen');
        edges.addClass('highlight');
    }

    function elementOf(id) {
        return id ? cy.getElementById(id) : cy.collection();
    }

    function inFocus(edge) {
        const focus = state.focus;
        return !focus || focus === edge.source || focus === edge.target || contains(focus, edge.source) || contains(focus, edge.target);
    }

    function keepViewport(keep, before) {
        if (keep && keep.fit) {
            cy.fit(undefined, PADDING);
            return;
        }
        const ids = keep && keep.anchor ? [keep.anchor] : (keep && keep.center) || [];
        const element = ids.reduce((collection, id) => collection.union(cy.getElementById(id)), cy.collection());
        if (element.empty()) {
            return;
        }
        if (before) {
            const after = element.renderedPosition();
            cy.panBy({x: before.x - after.x, y: before.y - after.y});
        } else {
            zoomTo(element);
        }
    }

    function zoomTo(element) {
        const box = element.boundingBox();
        const zoom = Math.min(FOCUS_ZOOM, (cy.width() - 2 * PADDING) / box.w, (cy.height() - 2 * PADDING) / box.h);
        const center = {x: box.x1 + box.w / 2, y: box.y1 + box.h / 2};
        cy.animate({zoom, pan: {x: cy.width() / 2 - center.x * zoom, y: cy.height() / 2 - center.y * zoom}, duration: 300});
    }

    function edgeChange(changes) {
        if (changes.size === 1 && !changes.has('same')) {
            return [...changes][0];
        }
        return changes.has('added') || changes.has('removed') ? 'changed' : null;
    }

    function label(node) {
        const parent = parentOf(node.id);
        if (node.kind === 'method') {
            return parent && state.byId.get(parent).kind === 'method' ? node.name : node.id.substring(node.id.indexOf('#') + 1);
        }
        if (node.kind === 'package' && parent) {
            return node.id.substring(parent.length + 1);
        }
        return node.name;
    }

    function select(id, partner, change) {
        const ticket = ++state.ticket;
        state.selected = id;
        state.partner = partner;
        state.change = change;
        cy.edges().filter(edge => !state.kinds.has(edge.data('kind')) && !isPicked({from: edge.source().id(), to: edge.target().id()})).remove();
        cy.elements().removeClass('chosen');
        cy.edges().removeClass('highlight');
        highlightSelected();
        renderSource(ticket);
        document.getElementById('details-note').hidden = true;
        const section = document.getElementById('details');
        const node = id && state.byId.get(id);
        if (!node && !(partner && isRest(id))) {
            section.hidden = true;
            return;
        }
        section.hidden = false;
        if (partner) {
            renderEdgeDetails(ticket);
            return;
        }
        document.getElementById('details-chart').hidden = !node.chart;
        document.getElementById('details-actions').replaceChildren(...actionButtons(nodeActions(id)));
        document.getElementById('details-name').textContent = label(node);
        const meta = document.getElementById('details-meta');
        meta.replaceChildren();
        meta.append(node.kind + ' ' + short(node.id));
        if (changeOf(node)) {
            const change = document.createElement('div');
            change.className = node.change;
            change.textContent = node.change + (node.previousId ? ' (was ' + short(node.previousId) + ')' : '');
            meta.append(change);
        }
        if (node.file) {
            const place = document.createElement('div');
            place.append(sourceLink(node.file + ':' + node.line, nodePlace(node, node.line, {})));
            meta.append(place);
        }
        const flow = document.getElementById('details-flow');
        flow.replaceChildren();
        details(id).then(found => {
            if (ticket === state.ticket) {
                flow.replaceChildren(...found.flow.map(line => flowLine(node, line)));
            }
        });
    }

    function renderEdgeDetails(ticket) {
        document.getElementById('details-chart').hidden = true;
        document.getElementById('details-actions').replaceChildren(...actionButtons(edgeActions()));
        document.getElementById('details-name').textContent = labelOf(state.selected) + ' → ' + labelOf(state.partner);
        const all = pickedEdges();
        const edges = listedEdges(all);
        document.getElementById('details-meta').replaceChildren(all.length + (all.length === 1 ? ' edge' : ' edges')
            + (edges.length < all.length ? ', the first ' + edges.length + ' with their places' : ''));
        const list = document.getElementById('details-flow');
        list.replaceChildren();
        sitesOf(edges).then(lists => {
            if (ticket !== state.ticket) {
                return;
            }
            const items = [];
            edges.forEach((edge, index) => {
                const header = document.createElement('li');
                header.className = ['edge', edge.change].filter(Boolean).join(' ');
                header.textContent = edge.kind + ' ' + short(edge.from) + ' → ' + short(edge.to);
                items.push(header);
                for (const site of lists[index]) {
                    const item = document.createElement('li');
                    const number = document.createElement('span');
                    number.className = 'line';
                    number.append(sourceLink(String(site.line), {file: site.file, line: site.line, commit: commitOfEdge(edge), change: edge.change}));
                    item.append(number, '  ' + siteLabel(site));
                    items.push(item);
                }
            });
            if (edges.length < all.length) {
                const more = document.createElement('li');
                more.className = 'edge';
                more.textContent = '… ' + (all.length - edges.length) + ' more edges; open the boxes at its ends to see them';
                items.push(more);
            }
            list.replaceChildren(...items);
        });
    }

    function listedEdges(edges) {
        const changed = edges.filter(edge => edge.change);
        return [...changed, ...edges.filter(edge => !edge.change)].slice(0, EDGE_DETAILS);
    }

    function flowLine(node, line) {
        const item = document.createElement('li');
        const number = document.createElement('span');
        number.className = 'line';
        if (line.line > 0) {
            number.append(sourceLink(String(line.line), nodePlace(node, line.line, {})));
        }
        item.append(number, '  '.repeat(line.depth));
        const target = line.text.startsWith('call ') ? line.text.substring(5) : null;
        if (target && state.byId.has(target)) {
            const link = document.createElement('a');
            link.textContent = short(line.text);
            link.addEventListener('click', () => go(target, null, false));
            item.append(link);
        } else {
            item.append(short(line.text));
        }
        return item;
    }

    function sourceLink(text, place) {
        if (!canOpen() || !place.file) {
            return document.createTextNode(text);
        }
        const link = document.createElement('a');
        link.textContent = text;
        link.addEventListener('click', () => open(place));
        return link;
    }

    function commitOfEdge(edge) {
        const commit = edge.change === 'removed' ? state.data.beforeCommit : state.data.commit;
        return commit || null;
    }

    function commitOf(id) {
        const node = state.byId.get(id);
        const commit = node && node.change === 'removed' ? state.data.beforeCommit : state.data.commit;
        return commit || null;
    }

    function openChart(id) {
        const node = state.byId.get(id);
        if (!node || !node.chart) {
            return;
        }
        chart.id = id;
        document.getElementById('chart').hidden = false;
        showLegend(true);
        document.getElementById('chart-title').textContent = short(node.id);
        if (!chart.cy) {
            chart.cy = cytoscape({container: document.getElementById('chart-graph'), style: chartStyles(), autoungrabify: true, autounselectify: true});
            const chartDrag = panOnDrag(chart.cy);
            chart.cy.on('tap', 'node.link', event => {
                if (chartDrag.moved()) {
                    return;
                }
                closeChart();
                go(event.target.data('target'), null, false);
            });
        }
        chart.cy.resize();
        chart.cy.elements().remove();
        details(id).then(found => {
            if (chart.id === id && state.byId.get(id) === node && found.chart) {
                drawChart(found.chart);
            }
        });
    }

    function drawChart(flowChart) {
        const elements = flowChart.boxes.map(box => ({group: 'nodes', data: {id: 'b' + box.id, label: boxLabel(box), target: box.target},
            position: {x: 0, y: box.id * CHART_ROW},
            classes: [box.kind.toLowerCase(), box.target && state.byId.has(box.target) ? 'link' : null, box.change && box.change.toLowerCase()]
                .filter(Boolean).join(' ')}));
        flowChart.arrows.forEach((arrow, index) => elements.push({group: 'edges', data: {id: 'a' + index, source: 'b' + arrow.from, target: 'b' + arrow.to}}));
        chart.cy.batch(() => {
            chart.cy.elements().remove();
            chart.cy.add(elements);
        });
        const layout = chart.cy.layout({
            name: 'elk', nodeDimensionsIncludeLabels: false, fit: false, animate: false, useElkEdgeGeometry: true, elkEdgeRadius: 6,
            elk: {
                'algorithm': 'layered',
                'elk.direction': 'DOWN',
                'elk.edgeRouting': 'ORTHOGONAL',
                'elk.layered.cycleBreaking.strategy': 'MODEL_ORDER',
                'elk.layered.considerModelOrder.strategy': 'NODES_AND_EDGES',
                'elk.layered.spacing.nodeNodeBetweenLayers': 30,
                'elk.spacing.nodeNode': 20
            }
        });
        layout.one('layoutstop', fitChart);
        runDirect(layout);
    }

    function fitChart() {
        const view = chart.cy;
        view.fit(undefined, PADDING);
        if (view.zoom() > CHART_ZOOM.max) {
            view.zoom(CHART_ZOOM.max);
            view.center();
        } else if (view.zoom() < CHART_ZOOM.min) {
            const start = view.getElementById('b0').position();
            view.zoom(CHART_ZOOM.min);
            view.pan({x: view.width() / 2 - start.x * CHART_ZOOM.min, y: PADDING * 2 - start.y * CHART_ZOOM.min});
        }
    }

    function closeChart() {
        chart.id = null;
        document.getElementById('chart').hidden = true;
        showLegend(false);
    }

    function showLegend(forChart) {
        document.getElementById('legend-graph').hidden = forChart;
        document.getElementById('legend-chart').hidden = !forChart;
    }

    function boxLabel(box) {
        const text = short(box.text);
        return text.length > CHART_LABEL ? text.substring(0, CHART_LABEL - 1) + '…' : text;
    }

    function renderKinds() {
        const fieldset = document.getElementById('kinds');
        const present = new Set(state.graph.edges.map(edge => edge.kind));
        const boxes = EDGE_KINDS.filter(kind => present.has(kind)).map(kind => {
            const box = document.createElement('input');
            box.type = 'checkbox';
            box.checked = state.kinds.has(kind);
            box.addEventListener('change', () => {
                if (box.checked) {
                    state.kinds.add(kind);
                } else {
                    state.kinds.delete(kind);
                }
                updateShown();
                render();
                select(state.selected, state.partner, state.change);
            });
            const labelElement = document.createElement('label');
            labelElement.append(box, ' ' + kind);
            return labelElement;
        });
        const legend = document.createElement('legend');
        legend.textContent = 'Edges';
        fieldset.replaceChildren(legend, ...boxes);
    }

    function renderChanges() {
        const list = document.getElementById('changes');
        const shown = changes();
        list.replaceChildren(...shown.map(change => {
            const item = document.createElement('li');
            item.className = change.change;
            item.textContent = short(change.text);
            item.addEventListener('click', () => {
                const ends = [change.target, change.to].filter(Boolean);
                if (state.picking && !ends.every(isShown)) {
                    include(ends);
                }
                go(change.target, change.to || null, Boolean(change.to));
            });
            return item;
        }));
        document.getElementById('changes-count').textContent = '(' + shown.length + ')';
        const excluded = state.graph.changes.filter(change => [change.target, change.to].some(id => id && state.excluded.has(id))).length;
        const link = document.getElementById('changes-excluded');
        link.textContent = '· ' + excluded + ' in excluded';
        link.title = 'Show the excluded nodes';
        link.hidden = excluded === 0;
        document.getElementById('changes-section').hidden = shown.length === 0 && excluded === 0;
    }

    function textWidth(text, size) {
        measure.font = size + 'px Helvetica Neue, Helvetica, sans-serif';
        return measure.measureText(text).width;
    }

    function chartWidth(node, padding) {
        return textWidth(node.data('label'), FONT.other) + padding;
    }

    function palette() {
        const css = getComputedStyle(document.documentElement);
        return name => css.getPropertyValue(name).trim();
    }

    function chartStyles() {
        const color = palette();
        return [
            {selector: 'node', style: {
                'label': 'data(label)', 'font-size': FONT.other, 'color': color('--text'), 'text-valign': 'center', 'text-halign': 'center',
                'shape': 'round-rectangle', 'width': node => chartWidth(node, 16), 'height': 26, 'padding': '0px',
                'border-width': 1, 'border-color': color('--border'), 'background-color': color('--node')
            }},
            {selector: 'node.start, node.end', style: {'shape': 'ellipse', 'width': node => chartWidth(node, 30), 'color': color('--muted')}},
            {selector: 'node.branch', style: {'shape': 'diamond', 'width': node => chartWidth(node, 50), 'height': 40,
                'background-color': color('--type')}},
            {selector: 'node.arm', style: {'background-opacity': 0, 'border-width': 0, 'font-style': 'italic', 'color': color('--muted')}},
            {selector: 'node.loop', style: {'shape': 'hexagon', 'width': node => chartWidth(node, 50), 'background-color': color('--package')}},
            {selector: 'node.call', style: {'color': color('--muted')}},
            {selector: 'node.call.link', style: {'color': color('--link'), 'border-color': color('--link')}},
            {selector: 'node.return', style: {'color': color('--muted')}},
            {selector: 'node.throw', style: {'shape': 'octagon', 'width': node => chartWidth(node, 30)}},
            ...['added', 'removed', 'inside'].map(change => ({selector: 'node.' + change, style: {'border-width': 2, 'border-color': color('--' + change)}})),
            {selector: 'edge', style: {
                'curve-style': 'bezier', 'width': 1, 'line-color': color('--muted'), 'target-arrow-color': color('--muted'),
                'target-arrow-shape': 'triangle', 'arrow-scale': 0.8
            }}
        ];
    }

    function styles() {
        const color = palette();
        const text = color('--text');
        const muted = color('--muted');
        const changes = ['added', 'removed', 'changed', 'inside'];
        return [
            {selector: 'node', style: {
                'label': 'data(label)', 'font-size': FONT.other, 'color': text, 'text-valign': 'center', 'text-halign': 'center',
                'shape': 'round-rectangle', 'width': 'data(width)', 'height': 'data(height)',
                'border-width': BORDER.width, 'border-color': color('--border-2'), 'background-color': color('--node')
            }},
            {selector: 'node.package', style: {'background-color': color('--package'), 'shape': 'cut-rectangle'}},
            {selector: 'node.module', style: {'background-color': color('--module'), 'shape': 'bottom-round-rectangle'}},
            {selector: 'node.type', style: {'background-color': color('--type')}},
            {selector: 'node.method', style: {'font-size': FONT.method, 'corner-radius': METHOD_RADIUS}},
            {selector: 'node.rest', style: {'border-style': 'dashed', 'border-color': color('--muted-2'), 'color': muted,
                'background-color': color('--package')}},
            {selector: 'node', style: {'padding': '0px'}},
            {selector: ':parent', style: {
                'text-valign': 'top', 'text-halign': 'center', 'text-margin-y': -4, 'padding': '12px',
                'background-opacity': 0.5, 'font-weight': 'bold'
            }},
            ...changes.map(change => ({selector: 'node.' + change, style: {'border-color': color('--' + change + '-2')}})),
            {selector: 'node.chosen', style: {'border-color': text, 'border-width': BORDER.chosen}},
            ...changes.map(change => ({selector: 'node.chosen.' + change, style: {'border-color': color('--' + change)}})),
            {selector: 'edge', style: {
                'curve-style': 'bezier', 'width': 'data(width)', 'line-color': muted, 'target-arrow-color': muted,
                'target-arrow-shape': 'triangle', 'arrow-scale': 0.8, 'opacity': 0.8
            }},
            {selector: 'edge.override', style: {'line-style': 'dotted', 'target-arrow-shape': 'triangle-backcurve', 'target-arrow-fill': 'hollow'}},
            {selector: 'edge.dependency', style: {'line-style': 'dashed', 'target-arrow-shape': 'vee'}},
            ...changes.map(change => ({selector: 'edge.' + change, style: {'line-color': color('--' + change), 'target-arrow-color': color('--' + change)}})),
            {selector: 'edge.background', style: {'width': 1, 'line-color': color('--muted-2'), 'target-arrow-color': color('--muted-2')}},
            ...changes.map(change => ({selector: 'edge.background.' + change,
                style: {'line-color': color('--' + change + '-2'), 'target-arrow-color': color('--' + change + '-2')}})),
            {selector: 'edge.highlight', style: {'opacity': 1, 'z-compound-depth': 'top',
                'underlay-color': color('--link'), 'underlay-opacity': HALO, 'underlay-padding': 2}},
            {selector: 'edge.hover', style: {'opacity': 1, 'z-compound-depth': 'top', 'line-color': color('--link'), 'target-arrow-color': color('--link'),
                'underlay-color': color('--link'), 'underlay-opacity': HALO, 'underlay-padding': 3}},
            {selector: 'node.hover', style: {'border-color': color('--link'), 'border-width': BORDER.chosen}}
        ];
    }

    if (window.ARCHFLOW_DATA) {
        window.archflowLoad(window.ARCHFLOW_DATA);
    }
})();

package com.yanny.archflow.lang.treesitter;

import org.treesitter.TSNode;
import org.treesitter.TSQueryCapture;
import org.treesitter.TSQueryCursor;
import org.treesitter.TSQueryMatch;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

public class CaptureTree {
    public static final class Syn {
        public final String kind;
        public final TSNode node;
        public final int start;
        public final int end;
        public final int line;
        public final int endLine;
        public final List<Syn> children = new ArrayList<>();

        Syn(String kind, TSNode node, CaptureTree syntax) {
            this.kind = kind;
            this.node = node;
            start = node.getStartByte();
            end = node.getEndByte();
            line = syntax.lineAt(start);
            endLine = syntax.lineAt(Math.max(start, end - 1));
        }

        public List<Syn> within(TSNode range) {
            if (range == null) {
                return List.of();
            }
            int from = range.getStartByte();
            int to = range.getEndByte();
            return children.stream().filter(child -> child.start >= from && child.end <= to).toList();
        }

        public List<Syn> outside(TSNode range) {
            if (range == null) {
                return children;
            }
            int from = range.getStartByte();
            int to = range.getEndByte();
            return children.stream().filter(child -> child.start < from || child.end > to).toList();
        }

        public Syn at(TSNode node) {
            if (node == null) {
                return null;
            }
            int from = node.getStartByte();
            return children.stream().filter(child -> child.start == from).findFirst().orElse(null);
        }

        public boolean contains(String kind) {
            return children.stream().anyMatch(child -> child.kind.equals(kind) || child.contains(kind));
        }
    }

    private final byte[] source;
    private final Grammar grammar;
    private final int[] lineStarts;
    public final Syn root;

    public CaptureTree(byte[] source, TSNode rootNode, Grammar grammar) {
        this.source = source;
        this.grammar = grammar;
        lineStarts = lineStarts(source);
        List<Syn> captured = new ArrayList<>();
        try (TSQueryCursor cursor = new TSQueryCursor()) {
            cursor.exec(grammar.query, rootNode);
            TSQueryMatch match = new TSQueryMatch();
            while (cursor.nextMatch(match)) {
                for (TSQueryCapture capture : match.getCaptures()) {
                    captured.add(new Syn(grammar.captures[capture.getIndex()], capture.getNode(), this));
                }
            }
        }
        captured.sort(Comparator.<Syn>comparingInt(syn -> syn.start).thenComparingInt(syn -> -syn.end));
        root = new Syn("program", rootNode, this);
        Deque<Syn> open = new ArrayDeque<>();
        open.push(root);
        for (Syn syn : captured) {
            while (open.size() > 1 && syn.end > open.peek().end) {
                open.pop();
            }
            open.peek().children.add(syn);
            open.push(syn);
        }
    }

    public String text(TSNode node) {
        return text(node.getStartByte(), node.getEndByte());
    }

    public String text(int start, int end) {
        return new String(source, start, end - start, StandardCharsets.UTF_8);
    }

    public String collapsed(TSNode node) {
        return collapse(text(node));
    }

    public String collapsed(int start, int end) {
        return collapse(text(start, end));
    }

    public static String collapse(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }


    public String string(TSNode node) {
        String text = text(node);
        return text.length() >= 2 ? text.substring(1, text.length() - 1) : text;
    }

    private static int[] lineStarts(byte[] source) {
        int[] starts = new int[16];
        int count = 1;
        for (int i = 0; i < source.length; i++) {
            if (source[i] == '\n') {
                if (count == starts.length) {
                    starts = Arrays.copyOf(starts, count * 2);
                }
                starts[count++] = i + 1;
            }
        }
        return Arrays.copyOf(starts, count);
    }

    public int lineAt(int offset) {
        int found = Arrays.binarySearch(lineStarts, offset);
        return found >= 0 ? found + 1 : -found - 1;
    }

    public int line(TSNode node) {
        return lineAt(node.getStartByte());
    }


    public TSNode field(TSNode node, String name) {
        TSNode child = node == null ? null : node.getChildByFieldId(grammar.field(name));
        return child == null || child.isNull() ? null : child;
    }

    public static List<TSNode> named(TSNode node) {
        List<TSNode> children = new ArrayList<>();
        for (int i = 0; i < node.getNamedChildCount(); i++) {
            children.add(node.getNamedChild(i));
        }
        return children;
    }

    public static TSNode named(TSNode node, String type) {
        for (int i = 0; i < node.getNamedChildCount(); i++) {
            TSNode child = node.getNamedChild(i);
            if (child.getType().equals(type)) {
                return child;
            }
        }
        return null;
    }

    public static boolean hasToken(TSNode node, String type, int before) {
        for (int i = 0; i < node.getChildCount(); i++) {
            TSNode child = node.getChild(i);
            if (child.getStartByte() >= before) {
                return false;
            }
            if (child.getType().equals(type)) {
                return true;
            }
        }
        return false;
    }
}

package com.yanny.archflow.lang.ada.gpr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class GprParser {
    record GprFile(List<String> withs, String name, String extended, boolean isAbstract, List<Statement> body) {
    }

    sealed interface Statement {
    }

    record Assignment(String name, Expression value) implements Statement {
    }

    record TypeDeclaration(String name, List<String> values) implements Statement {
    }

    record Attribute(String name, boolean indexed, Expression value) implements Statement {
    }

    record Case(Reference variable, List<When> alternatives) implements Statement {
    }

    record When(List<String> choices, List<Statement> statements) {
        boolean others() {
            return choices.isEmpty();
        }
    }

    sealed interface Expression {
    }

    record Literal(String value) implements Expression {
    }

    record ListValue(List<Expression> items) implements Expression {
    }

    record Concatenation(List<Expression> parts) implements Expression {
    }

    record Reference(List<String> names) implements Expression {
    }

    record AttributeReference(List<String> prefix, String attribute) implements Expression {
    }

    record External(Expression name, Expression fallback) implements Expression {
    }

    private record Token(String text, boolean string, int line) {
        boolean is(String word) {
            return !string && text.equalsIgnoreCase(word);
        }
    }

    private final String file;
    private final List<Token> tokens;
    private int position;

    private GprParser(String file, String text) {
        this.file = file;
        this.tokens = tokenize(file, text);
    }

    static GprFile parse(String file, String text) {
        return new GprParser(file, text).file();
    }

    private static List<Token> tokenize(String file, String text) {
        List<Token> tokens = new ArrayList<>();
        int line = 1;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
                i++;
            } else if (Character.isWhitespace(c)) {
                i++;
            } else if (text.startsWith("--", i)) {
                while (i < text.length() && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '"') {
                StringBuilder value = new StringBuilder();
                i++;
                while (true) {
                    if (i >= text.length()) {
                        throw new GprException(file + ":" + line + ": unterminated string");
                    }
                    if (text.charAt(i) == '"') {
                        if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                            value.append('"');
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    value.append(text.charAt(i++));
                }
                tokens.add(new Token(value.toString(), true, line));
            } else if (Character.isLetter(c)) {
                int start = i;
                while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '_')) {
                    i++;
                }
                tokens.add(new Token(text.substring(start, i), false, line));
            } else if (text.startsWith(":=", i) || text.startsWith("=>", i)) {
                tokens.add(new Token(text.substring(i, i + 2), false, line));
                i += 2;
            } else {
                tokens.add(new Token(String.valueOf(c), false, line));
                i++;
            }
        }
        return tokens;
    }

    private GprFile file() {
        List<String> withs = new ArrayList<>();
        while (peek().is("with") || peek().is("limited") && peekAt(1).is("with")) {
            accept("limited");
            expect("with");
            do {
                withs.add(string());
            } while (accept(","));
            expect(";");
        }
        boolean isAbstract = false;
        while (!peek().is("project")) {
            isAbstract |= next().is("abstract");
        }
        expect("project");
        String name = dottedName();
        String extended = null;
        if (accept("extends")) {
            accept("all");
            extended = string();
        }
        expect("is");
        List<Statement> body = statements(name);
        expect(";");
        return new GprFile(withs, name, extended, isAbstract, body);
    }

    private List<Statement> statements(String end) {
        List<Statement> statements = new ArrayList<>();
        while (true) {
            Token token = peek();
            if (end == null && (token.is("end") || token.is("when"))) {
                return statements;
            }
            if (token.is("end")) {
                next();
                if (!dottedName().equalsIgnoreCase(end)) {
                    throw error(token, "expected end " + end);
                }
                return statements;
            }
            Statement statement = statement();
            if (statement != null) {
                statements.add(statement);
            }
        }
    }

    private Statement statement() {
        Token token = next();
        if (token.is("for")) {
            String name = identifier();
            boolean indexed = false;
            if (accept("(")) {
                indexed = true;
                while (!accept(")")) {
                    next();
                }
            }
            expect("use");
            Expression value = expression();
            expect(";");
            return new Attribute(name.toLowerCase(Locale.ROOT), indexed, value);
        }
        if (token.is("type")) {
            String name = identifier();
            expect("is");
            expect("(");
            List<String> values = new ArrayList<>();
            do {
                values.add(string());
            } while (accept(","));
            expect(")");
            expect(";");
            return new TypeDeclaration(name, values);
        }
        if (token.is("case")) {
            List<String> names = new ArrayList<>(List.of(identifier()));
            while (accept(".")) {
                names.add(identifier());
            }
            Reference variable = new Reference(names);
            expect("is");
            List<When> alternatives = new ArrayList<>();
            while (accept("when")) {
                List<String> choices = new ArrayList<>();
                if (!accept("others")) {
                    do {
                        choices.add(string());
                    } while (accept("|"));
                }
                expect("=>");
                alternatives.add(new When(choices, statements(null)));
            }
            expect("end");
            expect("case");
            expect(";");
            return new Case(variable, alternatives);
        }
        if (token.is("package")) {
            skipPackage();
            return null;
        }
        if (token.is("null")) {
            expect(";");
            return null;
        }
        if (!token.string()) {
            String name = token.text();
            if (accept(":")) {
                dottedName();
            }
            expect(":=");
            Expression value = expression();
            expect(";");
            return new Assignment(name, value);
        }
        throw error(token, "unexpected \"" + token.text() + "\"");
    }

    private void skipPackage() {
        String name = identifier();
        if (accept("renames")) {
            dottedName();
            expect(";");
            return;
        }
        while (true) {
            Token token = next();
            if (token.is("end") && peek().is(name) && peekAt(1).is(";")) {
                next();
                next();
                return;
            }
        }
    }

    private Expression expression() {
        List<Expression> parts = new ArrayList<>();
        do {
            parts.add(term());
        } while (accept("&"));
        return parts.size() == 1 ? parts.getFirst() : new Concatenation(parts);
    }

    private Expression term() {
        Token token = peek();
        if (token.string()) {
            next();
            return new Literal(token.text());
        }
        if (accept("(")) {
            List<Expression> items = new ArrayList<>();
            if (!accept(")")) {
                do {
                    items.add(expression());
                } while (accept(","));
                expect(")");
            }
            return new ListValue(items);
        }
        if (token.is("external") || token.is("external_as_list")) {
            next();
            expect("(");
            Expression name = expression();
            Expression fallback = accept(",") ? expression() : null;
            expect(")");
            return new External(name, fallback);
        }
        return reference(identifier());
    }

    private Expression reference(String first) {
        List<String> names = new ArrayList<>(List.of(first));
        while (accept(".")) {
            names.add(identifier());
        }
        if (accept("'")) {
            String attribute = identifier();
            if (accept("(")) {
                while (!accept(")")) {
                    next();
                }
            }
            return new AttributeReference(names, attribute.toLowerCase(Locale.ROOT));
        }
        return new Reference(names);
    }

    private String dottedName() {
        StringBuilder name = new StringBuilder(identifier());
        while (accept(".")) {
            name.append('.').append(identifier());
        }
        return name.toString();
    }

    private String identifier() {
        Token token = next();
        if (token.string() || !Character.isLetter(token.text().charAt(0))) {
            throw error(token, "expected a name");
        }
        return token.text();
    }

    private String string() {
        Token token = next();
        if (!token.string()) {
            throw error(token, "expected a string");
        }
        return token.text();
    }

    private Token peek() {
        return peekAt(0);
    }

    private Token peekAt(int offset) {
        int index = position + offset;
        if (index >= tokens.size()) {
            int line = tokens.isEmpty() ? 1 : tokens.getLast().line();
            throw new GprException(file + ":" + line + ": unexpected end of file");
        }
        return tokens.get(index);
    }

    private Token next() {
        Token token = peek();
        position++;
        return token;
    }

    private boolean accept(String word) {
        if (position < tokens.size() && tokens.get(position).is(word)) {
            position++;
            return true;
        }
        return false;
    }

    private void expect(String word) {
        Token token = next();
        if (!token.is(word)) {
            throw error(token, "expected \"" + word + "\" but found \"" + token.text() + "\"");
        }
    }

    private GprException error(Token token, String message) {
        return new GprException(file + ":" + token.line() + ": " + message);
    }
}

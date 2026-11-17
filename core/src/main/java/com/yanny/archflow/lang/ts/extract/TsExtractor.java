package com.yanny.archflow.lang.ts.extract;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.yanny.archflow.lang.treesitter.Grammar;
import com.yanny.archflow.lang.ts.facts.PackageFacts;
import com.yanny.archflow.lang.ts.facts.TsFacts;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterTsx;
import org.treesitter.TreeSitterTypescript;

import java.nio.charset.StandardCharsets;
import java.util.List;

public final class TsExtractor {
    public static final String PACKAGE_JSON = "package.json";

    private static final String QUERY = """
            (import_statement) @import
            (export_statement) @export
            (function_declaration) @function
            (generator_function_declaration) @function
            (function_signature) @signature
            (class_declaration) @class
            (abstract_class_declaration) @class
            (class) @class
            (interface_declaration) @interface
            (enum_declaration) @enum
            (type_alias_declaration) @alias
            (internal_module) @namespace
            (method_definition) @method
            (method_signature) @method_signature
            (abstract_method_signature) @method_signature
            (public_field_definition) @field
            (property_signature) @property
            (class_static_block) @static_block
            (variable_declarator) @variable
            (arrow_function) @lambda
            (function_expression) @lambda
            (generator_function) @lambda
            (call_expression) @call
            (new_expression) @new
            (if_statement) @if
            (switch_statement) @switch
            (switch_case) @case
            (switch_default) @case
            (for_statement) @for
            (for_in_statement) @for_in
            (while_statement) @while
            (do_statement) @do
            (catch_clause) @catch
            (return_statement) @return
            (throw_statement) @throw
            (ternary_expression) @ternary
            (arguments (identifier) @ref)
            (array (identifier) @ref)
            (shorthand_property_identifier) @ref
            (pair value: (identifier) @ref)
            (return_statement (identifier) @ref)
            (assignment_expression right: (identifier) @ref)
            """;
    private static final String ELEMENTS = """
            (jsx_opening_element) @element
            (jsx_self_closing_element) @element
            (jsx_expression (identifier) @ref)
            """;

    private Grammar typescript;
    private Grammar tsx;

    public TsFacts extract(String file, String text) {
        if (file.endsWith(PACKAGE_JSON)) {
            return packageFacts(file, text);
        }
        Grammar grammar = file.endsWith(".ts") ? typescript() : tsx();
        try (TSParser parser = new TSParser()) {
            parser.setLanguage(grammar.language);
            try (TSTree tree = parser.parseString(null, text)) {
                Syntax syntax = new Syntax(text.getBytes(StandardCharsets.UTF_8), tree.getRootNode(), grammar);
                return new ModuleReader(file, syntax).module((int) Math.max(1, text.lines().count()));
            }
        }
    }

    private Grammar typescript() {
        if (typescript == null) {
            typescript = new Grammar(new TreeSitterTypescript(), QUERY);
        }
        return typescript;
    }

    private Grammar tsx() {
        if (tsx == null) {
            tsx = new Grammar(new TreeSitterTsx(), QUERY + ELEMENTS);
        }
        return tsx;
    }

    private static PackageFacts packageFacts(String file, String text) {
        try {
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            String entry = null;
            for (String key : List.of("types", "typings", "module", "main")) {
                if (entry == null) {
                    entry = string(json, key);
                }
            }
            return new PackageFacts(file, string(json, "name"), entry);
        } catch (RuntimeException e) {
            return new PackageFacts(file, null, null);
        }
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }
}

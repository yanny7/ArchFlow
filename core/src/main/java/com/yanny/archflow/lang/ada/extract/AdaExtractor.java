package com.yanny.archflow.lang.ada.extract;

import com.yanny.archflow.lang.ada.facts.AdaFacts;
import com.yanny.archflow.lang.treesitter.Grammar;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterAda;

import java.nio.charset.StandardCharsets;

public final class AdaExtractor {
    private static final String QUERY = """
            (compilation_unit) @unit
            (with_clause) @with
            (use_clause) @use
            (subunit) @subunit
            (generic_package_declaration) @generic
            (generic_subprogram_declaration) @generic
            (package_declaration) @package
            (package_body) @package_body
            (subprogram_declaration) @subprogram
            (null_procedure_declaration) @subprogram
            (subprogram_body) @subprogram_body
            (expression_function_declaration) @subprogram_body
            (subprogram_renaming_declaration) @subprogram_renaming
            (package_renaming_declaration) @package_renaming
            (generic_instantiation) @instantiation
            (body_stub) @stub
            (full_type_declaration) @type
            (private_type_declaration) @type
            (private_extension_declaration) @type
            (task_type_declaration) @task
            (single_task_declaration) @task
            (protected_type_declaration) @protected
            (single_protected_declaration) @protected
            (task_body) @task_body
            (protected_body) @protected_body
            (entry_declaration) @entry
            (entry_body) @entry_body
            (component_declaration) @component
            (object_declaration) @object
            (procedure_call_statement) @call
            (function_call) @function_call
            (term name: [(identifier) (selected_component)] @name)
            (if_statement) @if
            (case_statement) @case
            (case_statement_alternative) @alternative
            (loop_statement) @loop
            (exception_handler) @handler
            (selective_accept) @select
            (timed_entry_call) @select
            (conditional_entry_call) @select
            (asynchronous_select) @select
            (simple_return_statement) @return
            (extended_return_statement) @return
            (raise_statement) @raise
            (accept_statement) @accept
            """;

    private Grammar grammar;

    public AdaFacts extract(String file, String text) {
        if (grammar == null) {
            grammar = new Grammar(new TreeSitterAda(), QUERY);
        }
        try (TSParser parser = new TSParser()) {
            parser.setLanguage(grammar.language);
            try (TSTree tree = parser.parseString(null, text)) {
                AdaSyntax syntax = new AdaSyntax(text.getBytes(StandardCharsets.UTF_8), tree.getRootNode(), grammar);
                return new AdaReader(file, syntax).read();
            }
        }
    }
}

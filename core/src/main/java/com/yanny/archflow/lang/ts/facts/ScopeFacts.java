package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;
import java.util.List;

public record ScopeFacts(List<FunctionFacts> functions, List<TypeFacts> types, List<VariableFacts> variables,
                         List<NamespaceFacts> namespaces) implements Serializable {
    public ScopeFacts {
        functions = List.copyOf(functions);
        types = List.copyOf(types);
        variables = List.copyOf(variables);
        namespaces = List.copyOf(namespaces);
    }
}

package com.yanny.archflow.lang.java.facts;

import java.io.Serializable;
import java.util.List;

public record Implementation(List<TypeRef> types, FlowFact.Call reference, int line, int endLine, List<FlowFact> body) implements Serializable {
    public Implementation {
        types = List.copyOf(types);
        body = List.copyOf(body);
    }

    public boolean isLambda() {
        return reference == null;
    }
}

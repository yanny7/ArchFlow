package com.yanny.archflow.lang.java.facts;

import com.yanny.archflow.lang.FlowFact;
import java.io.Serializable;
import java.util.List;

public record Implementation(List<TypeRef> types, FlowFact.Call<CallFact> reference, int line, int endLine, List<FlowFact<CallFact>> body) implements Serializable {
    public Implementation {
        types = List.copyOf(types);
        body = List.copyOf(body);
    }

    public boolean isLambda() {
        return reference == null;
    }
}

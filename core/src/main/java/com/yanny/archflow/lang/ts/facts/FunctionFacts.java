package com.yanny.archflow.lang.ts.facts;

import com.yanny.archflow.lang.FlowFact;
import com.yanny.archflow.model.Location;

import java.io.Serializable;
import java.util.List;

public record FunctionFacts(String name, List<Param> params, TypeRef returnType, Location location, boolean declared,
                            List<FlowFact<CallFact>> body, List<FunctionFacts> nested) implements Serializable {
    public static final String CONSTRUCTOR = "constructor";
    public static final String STATIC_INIT = "<clinit>";
    public static final String INSTANCE_INIT = "<instance-init>";

    public FunctionFacts {
        params = List.copyOf(params);
        body = List.copyOf(body);
        nested = List.copyOf(nested);
    }

    public boolean overridable() {
        return !name.startsWith("<") && !name.equals(CONSTRUCTOR);
    }
}

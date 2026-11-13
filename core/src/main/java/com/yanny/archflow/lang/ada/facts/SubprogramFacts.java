package com.yanny.archflow.lang.ada.facts;

import com.yanny.archflow.lang.FlowFact;
import com.yanny.archflow.model.Location;

import java.io.Serializable;
import java.util.List;

public record SubprogramFacts(String name, List<Param> params, String result, Location location, boolean body,
                              boolean generic, String renames, List<FlowFact<CallFact>> flow) implements Declaration {
    public static final String TASK_BODY = "<body>";
    public static final String ELABORATION = "<clinit>";

    public SubprogramFacts {
        params = List.copyOf(params);
        flow = List.copyOf(flow);
    }

    public record Param(String name, String type, boolean defaulted) implements Serializable {
    }
}

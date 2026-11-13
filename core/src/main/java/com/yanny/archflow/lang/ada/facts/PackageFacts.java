package com.yanny.archflow.lang.ada.facts;

import com.yanny.archflow.model.Location;

import java.io.Serializable;
import java.util.List;

public record PackageFacts(String name, boolean body, boolean generic, Location location, List<Declaration> declarations,
                           List<String> uses, List<FlowFact> init, Location initLocation) implements Declaration {
    public PackageFacts {
        declarations = List.copyOf(declarations);
        uses = List.copyOf(uses);
        init = List.copyOf(init);
    }
}

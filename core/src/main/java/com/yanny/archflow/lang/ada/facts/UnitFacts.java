package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;
import java.util.List;

public record UnitFacts(String separateParent, List<Context> withs, List<String> uses, Declaration item) implements Serializable {
    public UnitFacts {
        withs = List.copyOf(withs);
        uses = List.copyOf(uses);
    }

    public record Context(String name, int line) implements Serializable {
    }
}

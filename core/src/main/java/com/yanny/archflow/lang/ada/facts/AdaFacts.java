package com.yanny.archflow.lang.ada.facts;

import java.util.List;

public record AdaFacts(String file, List<UnitFacts> units) {
    public AdaFacts {
        units = List.copyOf(units);
    }
}

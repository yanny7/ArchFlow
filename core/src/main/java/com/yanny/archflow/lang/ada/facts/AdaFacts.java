package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;
import java.util.List;

public record AdaFacts(String file, List<UnitFacts> units) implements Serializable {
    public AdaFacts {
        units = List.copyOf(units);
    }
}

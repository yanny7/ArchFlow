package com.yanny.archflow.lang.ada.facts;

import com.yanny.archflow.model.Location;

import java.io.Serializable;
import java.util.List;

public record TypeFacts(String name, Kind kind, String parent, List<String> progenitors, Location location,
                        List<Component> components, List<SubprogramFacts> operations, boolean body) implements Declaration {
    public enum Kind {
        RECORD,
        TAGGED,
        INTERFACE,
        TASK,
        PROTECTED,
        OTHER
    }

    public TypeFacts {
        progenitors = List.copyOf(progenitors);
        components = List.copyOf(components);
        operations = List.copyOf(operations);
    }

    public record Component(String name, String type, int line) implements Serializable {
    }
}

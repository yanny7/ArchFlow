package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;
import java.util.List;

public record TypeRef(String name, List<TypeRef> args, int line) implements Serializable {
    public static final String ARRAY = "Array";

    public TypeRef {
        args = List.copyOf(args);
    }
}

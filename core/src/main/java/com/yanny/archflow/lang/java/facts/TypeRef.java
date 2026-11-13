package com.yanny.archflow.lang.java.facts;

import java.io.Serializable;
import java.util.List;

public record TypeRef(String name, List<TypeRef> args, int dims, int line) implements Serializable {
    public TypeRef {
        args = List.copyOf(args);
    }

    public TypeRef withDims(int extra) {
        return new TypeRef(name, args, dims + extra, line);
    }

    public String erasedSimpleName() {
        return name.substring(name.lastIndexOf('.') + 1) + "[]".repeat(dims);
    }
}

package com.yanny.archflow.lang.ts.facts;

import com.yanny.archflow.model.Location;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public record TypeFacts(String name, Location location, TypeRef superclass, List<TypeRef> interfaces,
                        List<FieldFacts> fields, List<FunctionFacts> methods) implements Serializable {
    public TypeFacts {
        interfaces = List.copyOf(interfaces);
        fields = List.copyOf(fields);
        methods = List.copyOf(methods);
    }

    public List<TypeRef> supertypes() {
        List<TypeRef> supertypes = new ArrayList<>();
        if (superclass != null) {
            supertypes.add(superclass);
        }
        supertypes.addAll(interfaces);
        return supertypes;
    }
}

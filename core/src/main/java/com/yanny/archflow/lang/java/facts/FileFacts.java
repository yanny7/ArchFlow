package com.yanny.archflow.lang.java.facts;

import java.io.Serializable;
import java.util.List;

public record FileFacts(String file, String packageName, List<Import> imports, List<TypeFacts> types, String problem) implements Serializable {
    public FileFacts {
        imports = List.copyOf(imports);
        types = List.copyOf(types);
    }

    public static FileFacts failed(String file, String problem) {
        return new FileFacts(file, "", List.of(), List.of(), problem);
    }
}

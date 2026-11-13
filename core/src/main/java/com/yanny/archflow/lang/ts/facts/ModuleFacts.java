package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;
import java.util.List;

public record ModuleFacts(String file, int lines, List<Import> imports, List<Export> exports, ScopeFacts scope) implements TsFacts {
    public ModuleFacts {
        imports = List.copyOf(imports);
        exports = List.copyOf(exports);
    }
}

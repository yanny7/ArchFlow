package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;

public record RenamingFacts(String name, String renamed, int line) implements Declaration {
}

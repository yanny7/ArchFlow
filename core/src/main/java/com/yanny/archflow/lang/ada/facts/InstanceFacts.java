package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;

public record InstanceFacts(String name, String generic, boolean subprogram, int line) implements Declaration {
}

package com.yanny.archflow.lang.ada.facts;

public record InstanceFacts(String name, String generic, boolean subprogram, int line) implements Declaration {
}

package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public record VariableFacts(String name, TypeRef type, Receiver inferred) implements Serializable {
}

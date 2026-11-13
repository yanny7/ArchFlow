package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public record FieldFacts(String name, TypeRef type) implements Serializable {
}

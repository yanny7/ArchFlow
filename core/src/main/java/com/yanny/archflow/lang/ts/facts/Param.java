package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public record Param(String name, TypeRef type, boolean property) implements Serializable {
}

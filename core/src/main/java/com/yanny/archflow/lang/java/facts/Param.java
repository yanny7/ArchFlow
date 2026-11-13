package com.yanny.archflow.lang.java.facts;

import java.io.Serializable;

public record Param(String name, TypeRef type, boolean varargs) implements Serializable {
}

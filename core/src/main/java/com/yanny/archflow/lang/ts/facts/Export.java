package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public record Export(String name, String local, String from, int line) implements Serializable {
    public static final String ALL = "*";
    public static final String ASSIGNMENT = "=";
}

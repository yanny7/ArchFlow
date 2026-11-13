package com.yanny.archflow.lang.ts.facts;

public record Import(String local, String imported, String from, int line) {
    public static final String DEFAULT = "default";
    public static final String NAMESPACE = "*";
}

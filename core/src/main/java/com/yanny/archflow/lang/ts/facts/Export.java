package com.yanny.archflow.lang.ts.facts;

public record Export(String name, String local, String from, int line) {
    public static final String ALL = "*";
    public static final String ASSIGNMENT = "=";
}

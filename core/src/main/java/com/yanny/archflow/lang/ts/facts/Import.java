package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public record Import(String local, String imported, String from, int line) implements Serializable {
    public static final String DEFAULT = "default";
    public static final String NAMESPACE = "*";
}

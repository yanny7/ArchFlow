package com.yanny.archflow.lang.java.facts;

import java.io.Serializable;

public record Import(String name, boolean isStatic, boolean asterisk, int line) implements Serializable {
}

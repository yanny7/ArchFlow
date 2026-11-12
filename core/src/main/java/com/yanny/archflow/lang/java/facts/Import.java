package com.yanny.archflow.lang.java.facts;

public record Import(String name, boolean isStatic, boolean asterisk, int line) {
}

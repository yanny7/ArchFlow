package com.yanny.archflow.model;

import java.io.Serializable;

public record Location(String file, int line, int endLine) implements Serializable {
    public int lines() {
        return endLine - line + 1;
    }
}

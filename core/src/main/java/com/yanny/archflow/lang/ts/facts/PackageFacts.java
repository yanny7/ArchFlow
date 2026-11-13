package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public record PackageFacts(String file, String name, String entry) implements TsFacts {
    public String directory() {
        int slash = file.lastIndexOf('/');
        return slash < 0 ? "" : file.substring(0, slash);
    }
}

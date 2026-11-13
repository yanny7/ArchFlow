package com.yanny.archflow.history;

@FunctionalInterface
public interface Progress {
    Progress NONE = (phase, done, total) -> {
    };

    void report(String phase, int done, int total);
}

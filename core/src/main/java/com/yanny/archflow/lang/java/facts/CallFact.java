package com.yanny.archflow.lang.java.facts;

import java.io.Serializable;
import java.util.List;

public record CallFact(Receiver receiver, String name, List<Receiver> args, String text) implements Serializable {
    public CallFact {
        args = args == null ? null : List.copyOf(args);
    }

    public static CallFact anyArgs(Receiver receiver, String name, String text) {
        return new CallFact(receiver, name, null, text);
    }
}

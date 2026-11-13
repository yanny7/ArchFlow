package com.yanny.archflow.lang.java.facts;

import java.io.Serializable;
import java.util.List;

public sealed interface Receiver extends Serializable {
    record Implicit() implements Receiver {
    }

    record This() implements Receiver {
    }

    record Super() implements Receiver {
    }

    record Typed(TypeRef type) implements Receiver {
    }

    record Name(String name) implements Receiver {
    }

    record Field(Receiver receiver, String name) implements Receiver {
    }

    record Result(Receiver receiver, String method, List<Receiver> args) implements Receiver {
        public Result {
            args = List.copyOf(args);
        }
    }

    record Element(Receiver receiver) implements Receiver {
    }

    record Unknown() implements Receiver {
    }
}

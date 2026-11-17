package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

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

    record Result(Receiver receiver, String method) implements Receiver {
    }

    record Element(Receiver receiver) implements Receiver {
    }

    record Awaited(Receiver receiver) implements Receiver {
    }

    record Unknown() implements Receiver {
    }

    record Local(int up) implements Receiver {
    }
}

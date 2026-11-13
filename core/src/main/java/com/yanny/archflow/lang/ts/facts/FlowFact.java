package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;
import java.util.List;

public sealed interface FlowFact extends Serializable {
    int line();

    record Call(int line, Receiver receiver, String name, String text, boolean element) implements FlowFact {
    }

    record Branch(int line, String subject, List<Arm> arms) implements FlowFact {
        public Branch {
            arms = List.copyOf(arms);
        }
    }

    record Arm(String condition, List<FlowFact> facts) implements Serializable {
        public Arm {
            facts = List.copyOf(facts);
        }
    }

    record Loop(int line, String header, List<FlowFact> facts) implements FlowFact {
        public Loop {
            facts = List.copyOf(facts);
        }
    }

    record Return(int line) implements FlowFact {
    }

    record Throw(int line, String text) implements FlowFact {
    }
}

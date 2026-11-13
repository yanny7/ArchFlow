package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public sealed interface FlowFact extends Serializable {
    int line();

    record Call(int line, List<String> path, String receiverType, List<String> argTypes, String text, boolean certain) implements FlowFact {
        public Call {
            path = List.copyOf(path);
            argTypes = Collections.unmodifiableList(new ArrayList<>(argTypes));
        }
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

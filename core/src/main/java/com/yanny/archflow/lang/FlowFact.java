package com.yanny.archflow.lang;

import java.io.Serializable;
import java.util.List;

public sealed interface FlowFact<C> extends Serializable {
    int line();

    record Call<C>(int line, C call) implements FlowFact<C> {
    }

    record Branch<C>(int line, String subject, List<Arm<C>> arms) implements FlowFact<C> {
        public Branch {
            arms = List.copyOf(arms);
        }
    }

    record Arm<C>(String condition, List<FlowFact<C>> facts) implements Serializable {
        public Arm {
            facts = List.copyOf(facts);
        }
    }

    record Loop<C>(int line, String header, List<FlowFact<C>> facts) implements FlowFact<C> {
        public Loop {
            facts = List.copyOf(facts);
        }
    }

    record Return<C>(int line) implements FlowFact<C> {
    }

    record Throw<C>(int line, String text) implements FlowFact<C> {
    }
}

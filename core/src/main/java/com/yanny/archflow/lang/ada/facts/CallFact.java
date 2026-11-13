package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record CallFact(List<String> path, String receiverType, List<String> argTypes, String text, boolean certain) implements Serializable {
    public CallFact {
        path = List.copyOf(path);
        argTypes = Collections.unmodifiableList(new ArrayList<>(argTypes));
    }
}

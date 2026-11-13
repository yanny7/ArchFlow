package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public record CallFact(Receiver receiver, String name, String text, boolean element) implements Serializable {
}

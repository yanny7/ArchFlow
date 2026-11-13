package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;

public record ObjectFacts(String name, String type, int line) implements Declaration {
}

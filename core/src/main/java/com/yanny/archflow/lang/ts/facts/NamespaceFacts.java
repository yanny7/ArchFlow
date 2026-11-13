package com.yanny.archflow.lang.ts.facts;

import com.yanny.archflow.model.Location;

import java.io.Serializable;

public record NamespaceFacts(String name, Location location, ScopeFacts scope) implements Serializable {
}

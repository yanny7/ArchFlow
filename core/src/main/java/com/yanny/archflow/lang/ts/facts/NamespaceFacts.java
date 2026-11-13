package com.yanny.archflow.lang.ts.facts;

import com.yanny.archflow.model.Location;

public record NamespaceFacts(String name, Location location, ScopeFacts scope) {
}

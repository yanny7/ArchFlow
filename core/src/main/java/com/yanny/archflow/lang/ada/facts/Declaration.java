package com.yanny.archflow.lang.ada.facts;

public sealed interface Declaration permits PackageFacts, SubprogramFacts, TypeFacts, ObjectFacts, InstanceFacts, RenamingFacts {
    String name();
}

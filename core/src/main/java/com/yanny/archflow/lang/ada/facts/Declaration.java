package com.yanny.archflow.lang.ada.facts;

import java.io.Serializable;

public sealed interface Declaration extends Serializable permits PackageFacts, SubprogramFacts, TypeFacts, ObjectFacts, InstanceFacts, RenamingFacts {
    String name();
}

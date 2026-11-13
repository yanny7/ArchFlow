package com.yanny.archflow.lang.ts.facts;

public sealed interface TsFacts permits ModuleFacts, PackageFacts {
    String file();
}

package com.yanny.archflow.lang.ts.facts;

import java.io.Serializable;

public sealed interface TsFacts extends Serializable permits ModuleFacts, PackageFacts {
    String file();
}

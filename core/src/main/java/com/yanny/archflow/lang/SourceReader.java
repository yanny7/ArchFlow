package com.yanny.archflow.lang;

import java.io.IOException;

@FunctionalInterface
public interface SourceReader {
    String read(String path) throws IOException;
}

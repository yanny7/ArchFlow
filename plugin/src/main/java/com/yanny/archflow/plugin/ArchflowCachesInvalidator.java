package com.yanny.archflow.plugin;

import com.intellij.ide.caches.CachesInvalidator;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.util.io.FileUtil;

import java.nio.file.Path;

public final class ArchflowCachesInvalidator extends CachesInvalidator {
    static Path cacheDir() {
        return Path.of(PathManager.getSystemPath(), "archflow");
    }

    @Override
    public void invalidateCaches() {
        FileUtil.delete(cacheDir().toFile());
    }
}

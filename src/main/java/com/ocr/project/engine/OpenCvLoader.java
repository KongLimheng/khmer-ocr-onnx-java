package com.ocr.project.engine;

import nu.pattern.OpenCV;

/**
 * Thread-safe, idempotent native OpenCV loader usable from both Spring beans and unit tests.
 */
public final class OpenCvLoader {

    private static volatile boolean loaded = false;

    private OpenCvLoader() {
    }

    public static void ensureLoaded() {
        if (!loaded) {
            synchronized (OpenCvLoader.class) {
                if (!loaded) {
                    OpenCV.loadLocally();
                    loaded = true;
                }
            }
        }
    }
}

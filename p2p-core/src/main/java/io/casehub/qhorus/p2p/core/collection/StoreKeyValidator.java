package io.casehub.qhorus.p2p.core.collection;

import java.nio.file.Path;

public final class StoreKeyValidator {

    private StoreKeyValidator() {}

    public static void validate(String key, Path baseDir) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("Key must not be null or empty");
        }
        if (key.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Key must not contain null bytes");
        }
        if (key.startsWith("/")) {
            throw new IllegalArgumentException("Key must not be an absolute path: " + key);
        }
        Path resolved = baseDir.resolve(key).normalize();
        if (!resolved.startsWith(baseDir.normalize())) {
            throw new IllegalArgumentException("Key must not escape base directory: " + key);
        }
    }
}

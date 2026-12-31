package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.LocalStore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

public class FolderStore implements LocalStore<String, byte[]> {

    private final Path directory;
    private final List<BiConsumer<String, byte[]>> listeners = new CopyOnWriteArrayList<>();

    private FolderStore(Path directory) {
        this.directory = directory;
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static FolderStore at(Path directory) {
        return new FolderStore(directory);
    }

    @Override
    public void write(String key, byte[] value) {
        StoreKeyValidator.validate(key, directory);
        try {
            Path target = directory.resolve(key);
            Path temp   = Files.createTempFile(directory, key, ".tmp");
            Files.write(temp, value);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            listeners.forEach(l -> l.accept(key, value));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public byte[] read(String key) {
        StoreKeyValidator.validate(key, directory);
        Path file = directory.resolve(key);
        if (!Files.exists(file)) {return null;}
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void remove(String key) {
        StoreKeyValidator.validate(key, directory);
        try {
            Files.deleteIfExists(directory.resolve(key));
            listeners.forEach(l -> l.accept(key, null));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public boolean isSelfReplicating() {
        return false;
    }

    @Override
    public void triggerSync() {}

    @Override
    public void registerChangeListener(BiConsumer<String, byte[]> listener) {
        listeners.add(listener);
    }
}

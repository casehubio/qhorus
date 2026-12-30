package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.LocalStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FolderStoreTest extends LocalStoreContractTest {

    @TempDir
    Path tempDir;

    @Override
    LocalStore<String, byte[]> createStore() {
        return FolderStore.at(tempDir);
    }

    @Override
    boolean expectedSelfReplicating() {
        return false;
    }

    @Test
    void write_creates_file_on_disk() {
        var store = FolderStore.at(tempDir);
        store.write("policy.yaml", "content: true".getBytes());
        assertThat(Files.exists(tempDir.resolve("policy.yaml"))).isTrue();
    }
}

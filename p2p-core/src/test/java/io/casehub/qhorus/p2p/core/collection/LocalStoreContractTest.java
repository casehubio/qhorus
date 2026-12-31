package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.LocalStore;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

abstract class LocalStoreContractTest {

    abstract LocalStore<String, byte[]> createStore();

    abstract boolean expectedSelfReplicating();

    @Test
    void put_then_get_returns_value() {
        var store = createStore();
        byte[] value = "content".getBytes();
        store.write("key1", value);
        assertThat(store.read("key1")).isEqualTo(value);
    }

    @Test
    void delete_then_get_returns_null() {
        var store = createStore();
        store.write("key1", "content".getBytes());
        store.remove("key1");
        assertThat(store.read("key1")).isNull();
    }

    @Test
    void overwrite_returns_latest() {
        var store = createStore();
        store.write("key1", "v1".getBytes());
        store.write("key1", "v2".getBytes());
        assertThat(store.read("key1")).isEqualTo("v2".getBytes());
    }

    @Test
    void read_nonexistent_returns_null() {
        var store = createStore();
        assertThat(store.read("no-such-key")).isNull();
    }

    @Test
    void isSelfReplicating_returns_correct_value() {
        assertThat(createStore().isSelfReplicating()).isEqualTo(expectedSelfReplicating());
    }

    @Test
    void registerChangeListener_fires_on_write() {
        var store = createStore();
        var received = new AtomicReference<String>();
        store.registerChangeListener((k, v) -> received.set(k));
        store.write("key1", "content".getBytes());
        assertThat(received.get()).isEqualTo("key1");
    }

    @Test
    void write_rejects_path_traversal() {
        var store = createStore();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.write("../escape", "data".getBytes()))
                                       .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void read_rejects_path_traversal() {
        var store = createStore();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.read("../escape"))
                                       .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void remove_rejects_path_traversal() {
        var store = createStore();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.remove("../escape"))
                                       .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void write_rejects_absolute_path() {
        var store = createStore();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.write("/etc/passwd", "data".getBytes()))
                                       .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void write_rejects_null_byte_in_key() {
        var store = createStore();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.write("key\0evil", "data".getBytes()))
                                       .isInstanceOf(IllegalArgumentException.class);
    }

}

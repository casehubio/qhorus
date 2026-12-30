package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.LocalStore;

class KeyValueStoreTest extends LocalStoreContractTest {

    @Override
    LocalStore<String, byte[]> createStore() {
        return KeyValueStore.inMemory();
    }

    @Override
    boolean expectedSelfReplicating() {
        return false;
    }
}

package io.casehub.qhorus.persistence.memory.contract;

import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.persistence.memory.InMemoryCorpusCandidateStore;

class InMemoryCorpusCandidateStoreTest extends CorpusCandidateStoreContractTest {

    private final InMemoryCorpusCandidateStore store = new InMemoryCorpusCandidateStore();

    @Override
    protected CorpusCandidateStore store() {
        return store;
    }

    @Override
    protected void reset() {
        store.clear();
    }
}

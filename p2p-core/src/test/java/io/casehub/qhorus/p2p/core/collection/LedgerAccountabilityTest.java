package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerAccountabilityTest {

    private static final io.casehub.qhorus.p2p.api.collection.CollectionSerializer<String, byte[]> BYTE_SERIALIZER = JsonCollectionSerializer.forType(byte[].class);

    private Ed25519Identity identityProvider;
    private PeerIdentity identity;
    private EventLog eventLog;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        identity = identityProvider.generate();
        eventLog = new EventLog(identityProvider);
    }

    @Test
    void audited_collection_posts_DATA_event_on_put(@TempDir Path tempDir) {
        var collection = CollectionBuilder.<String, byte[]>named("playbooks")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(FolderStore.at(tempDir))
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .eventLog(eventLog)
                .audited(true)
                .build();
        collection.put("deploy.yaml", "content".getBytes());
        var entries = eventLog.entriesForAgent(identity.did());
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).domain()).isEqualTo(EventDomain.DATA);
        assertThat(entries.get(0).eventType()).isEqualTo("COLLECTION_WRITE");
    }

    @Test
    void audited_collection_posts_DATA_event_on_delete(@TempDir Path tempDir) {
        var collection = CollectionBuilder.<String, byte[]>named("playbooks")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(FolderStore.at(tempDir))
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .eventLog(eventLog)
                .audited(true)
                .build();
        collection.put("deploy.yaml", "content".getBytes());
        collection.delete("deploy.yaml");
        var entries = eventLog.entriesForAgent(identity.did());
        assertThat(entries).hasSize(2);
        assertThat(entries.get(1).eventType()).isEqualTo("COLLECTION_DELETE");
    }

    @Test
    void non_audited_collection_posts_nothing() {
        var collection = CollectionBuilder.<String, byte[]>named("config")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(KeyValueStore.inMemory())
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .eventLog(eventLog)
                .audited(false)
                .build();
        collection.put("key", "value".getBytes());
        assertThat(eventLog.entriesForAgent(identity.did())).isEmpty();
    }

    @Test
    void event_payload_contains_content_hash_not_content(@TempDir Path tempDir) {
        var collection = CollectionBuilder.<String, byte[]>named("playbooks")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(FolderStore.at(tempDir))
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .eventLog(eventLog)
                .audited(true)
                .build();
        collection.put("deploy.yaml", "secret-content".getBytes());
        var payload = eventLog.entriesForAgent(identity.did()).get(0).payload();
        assertThat(payload).contains("contentHash");
        assertThat(payload).doesNotContain("secret-content");
    }

    @Test
    void event_is_signed_with_writing_agents_did(@TempDir Path tempDir) {
        var collection = CollectionBuilder.<String, byte[]>named("playbooks")
                .semantic(CollectionSemantic.LAST_WRITE)
                .store(FolderStore.at(tempDir))
                .identity(identity)
                .serializer(BYTE_SERIALIZER)
                .eventLog(eventLog)
                .audited(true)
                .build();
        collection.put("deploy.yaml", "content".getBytes());
        var entry = eventLog.entriesForAgent(identity.did()).get(0);
        assertThat(entry.agentDid()).isEqualTo(identity.did());
    }
}

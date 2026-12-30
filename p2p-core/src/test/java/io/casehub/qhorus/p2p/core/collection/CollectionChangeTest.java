package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.ChangeType;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionChangeTest {

    @Test
    void content_hash_is_deterministic() {
        byte[] value = "playbook-content".getBytes();
        byte[] hash1 = CollectionChange.computeContentHash(value);
        byte[] hash2 = CollectionChange.computeContentHash(value);
        assertThat(hash1).isEqualTo(hash2);
    }

    @Test
    void different_values_produce_different_hashes() {
        byte[] hash1 = CollectionChange.computeContentHash("value-a".getBytes());
        byte[] hash2 = CollectionChange.computeContentHash("value-b".getBytes());
        assertThat(hash1).isNotEqualTo(hash2);
    }

    @Test
    void envelope_roundtrip_preserves_all_fields() {
        var change = new CollectionChange(
                "playbooks", "deploy.yaml", "content".getBytes(), ChangeType.PUT,
                HybridLogicalClock.of(1000L, 1), "did:key:abc",
                CollectionChange.computeContentHash("content".getBytes()),
                new byte[]{1, 2, 3});
        var envelope = new CollectionEnvelope(change);
        byte[] serialized = envelope.serialize();
        CollectionEnvelope restored = CollectionEnvelope.deserialize(serialized);
        assertThat(restored.change().collectionName()).isEqualTo("playbooks");
        assertThat(restored.change().key()).isEqualTo("deploy.yaml");
        assertThat(restored.change().value()).isEqualTo("content".getBytes());
        assertThat(restored.change().changeType()).isEqualTo(ChangeType.PUT);
        assertThat(restored.change().agentDid()).isEqualTo("did:key:abc");
        assertThat(restored.change().contentHash()).isEqualTo(change.contentHash());
        assertThat(restored.change().signature()).isEqualTo(new byte[]{1, 2, 3});
    }
}

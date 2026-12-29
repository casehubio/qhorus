package io.casehub.qhorus.p2p.quarkus.identity;

import jakarta.enterprise.inject.Instance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class PeerIdentityActorIdProviderTest {

    private Instance<P2PActorIdMapping> mappingInstance;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mappingInstance = Mockito.mock(Instance.class);
        when(mappingInstance.isResolvable()).thenReturn(false);
    }

    @Test
    void did_instanceId_resolves_to_p2p_prefix() {
        var provider = new PeerIdentityActorIdProvider(mappingInstance);
        String result = provider.resolve("did:key:z6MkhaXgBZDvotDkL5257faiztiGiC2QtKLGpbnnEGta2doK");
        assertEquals("p2p:z6MkhaXgBZDvotDkL5257faiztiGiC2QtKLGpbnnEGta2doK", result);
    }

    @Test
    void non_did_instanceId_passes_through() {
        var provider = new PeerIdentityActorIdProvider(mappingInstance);
        String result = provider.resolve("claudony-worker-abc123");
        assertEquals("claudony-worker-abc123", result);
    }

    @Test
    void custom_mapping_overrides_deterministic() {
        P2PActorIdMapping mapping = Mockito.mock(P2PActorIdMapping.class);
        when(mapping.mapDid("did:key:z6Mk123")).thenReturn(Optional.of("analyst@v1"));
        when(mappingInstance.isResolvable()).thenReturn(true);
        when(mappingInstance.get()).thenReturn(mapping);

        var provider = new PeerIdentityActorIdProvider(mappingInstance);
        String result = provider.resolve("did:key:z6Mk123");
        assertEquals("analyst@v1", result);
    }

    @Test
    void custom_mapping_returns_empty_falls_back_to_deterministic() {
        P2PActorIdMapping mapping = Mockito.mock(P2PActorIdMapping.class);
        when(mapping.mapDid("did:key:z6Mk456")).thenReturn(Optional.empty());
        when(mappingInstance.isResolvable()).thenReturn(true);
        when(mappingInstance.get()).thenReturn(mapping);

        var provider = new PeerIdentityActorIdProvider(mappingInstance);
        String result = provider.resolve("did:key:z6Mk456");
        assertEquals("p2p:z6Mk456", result);
    }

    @Test
    void null_instanceId_returns_null() {
        var provider = new PeerIdentityActorIdProvider(mappingInstance);
        assertNull(provider.resolve(null));
    }

    @Test
    void empty_instanceId_returns_empty() {
        var provider = new PeerIdentityActorIdProvider(mappingInstance);
        assertEquals("", provider.resolve(""));
    }
}

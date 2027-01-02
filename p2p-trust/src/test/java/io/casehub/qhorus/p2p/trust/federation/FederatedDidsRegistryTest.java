package io.casehub.qhorus.p2p.trust.federation;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FederatedDidsRegistryTest {

    @Test
    void foreign_only_returns_federated_minus_locally_active() {
        var registry = new FederatedDidsRegistry();
        registry.addFederatedDid("did:key:foreign1");
        registry.addFederatedDid("did:key:dual");
        registry.addLocallyActiveDid("did:key:dual");
        registry.addLocallyActiveDid("did:key:local1");
        assertThat(registry.foreignOnly()).containsExactly("did:key:foreign1");
    }

    @Test
    void dual_mesh_did_is_not_in_foreign_only() {
        var registry = new FederatedDidsRegistry();
        registry.addFederatedDid("did:key:dual");
        registry.addLocallyActiveDid("did:key:dual");
        assertThat(registry.foreignOnly()).isEmpty();
    }

    @Test
    void clear_federated_dids_empties_the_set() {
        var registry = new FederatedDidsRegistry();
        registry.addFederatedDid("did:key:foreign1");
        registry.clearFederatedDids();
        assertThat(registry.federatedDids()).isEmpty();
    }

    @Test
    void did_removed_from_credential_is_removed_from_federated() {
        var registry = new FederatedDidsRegistry();
        registry.addFederatedDid("did:key:a");
        registry.addFederatedDid("did:key:b");
        registry.clearFederatedDids();
        registry.addFederatedDid("did:key:b");
        assertThat(registry.foreignOnly()).containsExactly("did:key:b");
    }
}

package io.casehub.qhorus.p2p.trust.federation;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.trust.InteractionGraph;
import io.casehub.qhorus.p2p.trust.NetworkTrustProjection;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

class FederationE2ETest {

    private final TrustTierConfig tierConfig = TrustTierConfig.defaults();
    private final NetworkTrustProjection ntp = new NetworkTrustProjection();

    @Test
    void complete_federation_lifecycle_produces_bounded_foreign_trust() {
        var graph = buildLocalGraph();
        var localTrust = ntp.computeGlobalTrust(graph, Set.of("did:key:t4a", "did:key:t4b"));
        double localT4aTrustBefore = localTrust.get("did:key:t4a");

        var fedState = activeStateWithCredential("mesh-beta", 0.3,
                Map.of("did:key:foreign1", 0.6, "did:key:foreign2", 0.3, "did:key:foreign3", 0.1));

        var builder = new FederationGraphBuilder();
        builder.buildFederationEdges(graph, fedState, null, tierConfig,
                Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                        "did:key:local1", 0.5, "did:key:local2", 0.3));

        var federatedTrust = ntp.computeGlobalTrust(graph, Set.of("did:key:t4a", "did:key:t4b"));

        assertThat(federatedTrust.get("did:key:foreign1")).isGreaterThan(0.0);
        assertThat(federatedTrust.get("did:key:foreign2")).isGreaterThan(0.0);
        assertThat(federatedTrust.get("did:key:foreign3")).isGreaterThan(0.0);

        assertThat(federatedTrust.get("did:key:foreign1"))
                .isGreaterThan(federatedTrust.get("did:key:foreign2"));
        assertThat(federatedTrust.get("did:key:foreign2"))
                .isGreaterThan(federatedTrust.get("did:key:foreign3"));

        double anchorTrust = federatedTrust.get("did:mesh:mesh-beta");
        double foreignTotal = federatedTrust.get("did:key:foreign1")
                + federatedTrust.get("did:key:foreign2")
                + federatedTrust.get("did:key:foreign3");
        assertThat(foreignTotal).isLessThan(anchorTrust * 1.5);
    }

    @Test
    void revocation_zeroes_foreign_trust_after_rebuild() {
        var graph = buildLocalGraph();
        var fedState = activeStateWithCredential("mesh-beta", 0.3,
                Map.of("did:key:foreign1", 0.5));
        var networkTrust = Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                "did:key:local1", 0.5, "did:key:local2", 0.3);

        var builder = new FederationGraphBuilder();
        builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);

        var beforeRevoke = ntp.computeGlobalTrust(graph, Set.of("did:key:t4a", "did:key:t4b"));
        assertThat(beforeRevoke.get("did:key:foreign1")).isGreaterThan(0.0);

        fedState.federation("mesh-beta").transitionTo(FederationStatus.REVOKING);
        fedState.federation("mesh-beta").zeroDiscountFactor();

        builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);

        var afterRevoke = ntp.computeGlobalTrust(graph, Set.of("did:key:t4a", "did:key:t4b"));
        assertThat(afterRevoke.getOrDefault("did:key:foreign1", 0.0)).isEqualTo(0.0);
        assertThat(afterRevoke.getOrDefault("did:mesh:mesh-beta", 0.0)).isEqualTo(0.0);
    }

    @Test
    void multi_federation_dilutes_each_anchor_share() {
        var graph = buildLocalGraph();
        var fedState = new FederationState();
        addActiveFederation(fedState, "mesh-alpha", 0.15,
                Map.of("did:key:alpha1", 0.5, "did:key:alpha2", 0.5));
        addActiveFederation(fedState, "mesh-beta", 0.15,
                Map.of("did:key:beta1", 0.5, "did:key:beta2", 0.5));
        var networkTrust = Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                "did:key:local1", 0.5, "did:key:local2", 0.3);

        var builder = new FederationGraphBuilder();
        builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);

        var globalTrust = ntp.computeGlobalTrust(graph, Set.of("did:key:t4a", "did:key:t4b"));

        double alphaTrust = globalTrust.getOrDefault("did:mesh:mesh-alpha", 0.0);
        double betaTrust = globalTrust.getOrDefault("did:mesh:mesh-beta", 0.0);
        assertThat(alphaTrust).isCloseTo(betaTrust, offset(0.01));
        assertThat(alphaTrust).isGreaterThan(0.0);

        double alpha1 = globalTrust.getOrDefault("did:key:alpha1", 0.0);
        double beta1 = globalTrust.getOrDefault("did:key:beta1", 0.0);
        assertThat(alpha1).isCloseTo(beta1, offset(0.01));
    }

    @Test
    void state_machine_full_lifecycle() {
        var record = FederationRecord.pending("mesh-beta", 0.3);
        assertThat(record.status()).isEqualTo(FederationStatus.PENDING_OWN_VOTE);

        record.transitionTo(FederationStatus.OFFER_SENT);
        assertThat(record.status()).isEqualTo(FederationStatus.OFFER_SENT);

        record.transitionTo(FederationStatus.ACTIVE);
        assertThat(record.status()).isEqualTo(FederationStatus.ACTIVE);
        assertThat(record.discountFactor()).isEqualTo(0.3);

        record.transitionTo(FederationStatus.REVOKING);
        assertThat(record.status()).isEqualTo(FederationStatus.REVOKING);

        record.transitionTo(FederationStatus.REVOKED);
        assertThat(record.status()).isEqualTo(FederationStatus.REVOKED);
    }

    private InteractionGraph buildLocalGraph() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:t4a", "did:key:local1", 10.0);
        graph.addInteraction("did:key:t4a", "did:key:local2", 5.0);
        graph.addInteraction("did:key:t4b", "did:key:local1", 8.0);
        graph.addInteraction("did:key:t4b", "did:key:local2", 3.0);
        graph.addInteraction("did:key:local1", "did:key:t4a", 4.0);
        graph.addInteraction("did:key:local2", "did:key:t4b", 2.0);
        return graph;
    }

    private FederationState activeStateWithCredential(String meshId, double discount,
                                                       Map<String, Double> scores) {
        var state = new FederationState();
        addActiveFederation(state, meshId, discount, scores);
        return state;
    }

    private void addActiveFederation(FederationState state, String meshId,
                                      double discount, Map<String, Double> scores) {
        var record = FederationRecord.pending(meshId, discount);
        record.transitionTo(FederationStatus.OFFER_SENT);
        record.transitionTo(FederationStatus.ACTIVE);
        record.setLatestCredential(new FederationCredential(
                scores, Map.of(), scores.size(), 1.0,
                System.currentTimeMillis(), 172_800_000L,
                MerkleHash.genesis(), List.of(), List.of(), List.of()));
        state.addFederation(record);
    }
}

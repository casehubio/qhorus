package io.casehub.qhorus.p2p.trust.federation;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.trust.InteractionGraph;
import io.casehub.qhorus.p2p.trust.NetworkTrustProjection;
import io.casehub.qhorus.p2p.trust.TrustTier;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

class FederationAnchorSeedingTest {

    private final TrustTierConfig tierConfig = TrustTierConfig.defaults();

    @Nested
    class WScaledEdgeWeight {

        @Test
        void w_scaled_edge_weight_equals_discountFactor_times_totalOutgoingWeight() {
            var graph = new InteractionGraph();
            for (int i = 0; i < 200; i++) {
                graph.addInteraction("did:key:t4", "did:key:peer" + i, 1.0);
            }
            assertThat(graph.totalOutgoingWeight("did:key:t4")).isEqualTo(200.0);

            double discountFactor = 0.3;
            double W = graph.totalOutgoingWeight("did:key:t4");
            graph.addInteraction("did:key:t4", "did:mesh:beta", discountFactor * W);

            var matrix = graph.normalizedMatrix();
            double anchorShare = matrix.get("did:key:t4").getOrDefault("did:mesh:beta", 0.0);
            assertThat(anchorShare).isCloseTo(0.3 / 1.3, offset(0.001));
        }

        @Test
        void discount_factor_zero_produces_zero_trust_flow() {
            var graph = new InteractionGraph();
            graph.addInteraction("did:key:t4", "did:key:peer1", 1.0);
            double W = graph.totalOutgoingWeight("did:key:t4");
            graph.addInteraction("did:key:t4", "did:mesh:beta", 0.0 * W);
            var matrix = graph.normalizedMatrix();
            double anchorShare = matrix.get("did:key:t4").getOrDefault("did:mesh:beta", 0.0);
            assertThat(anchorShare).isEqualTo(0.0);
        }

        @Test
        void discount_factor_one_produces_50_percent_trust_flow() {
            var graph = new InteractionGraph();
            graph.addInteraction("did:key:t4", "did:key:peer1", 5.0);
            double W = graph.totalOutgoingWeight("did:key:t4");
            graph.addInteraction("did:key:t4", "did:mesh:beta", 1.0 * W);
            var matrix = graph.normalizedMatrix();
            double anchorShare = matrix.get("did:key:t4").getOrDefault("did:mesh:beta", 0.0);
            assertThat(anchorShare).isCloseTo(0.5, offset(0.001));
        }
    }

    @Nested
    class ClearThenRebuild {

        @Test
        void clear_then_rebuild_prevents_edge_accumulation() {
            var graph = new InteractionGraph();
            graph.addInteraction("did:key:t4", "did:key:peer1", 10.0);

            double W1 = graph.totalOutgoingWeight("did:key:t4");
            graph.addInteraction("did:key:t4", "did:mesh:beta", 0.3 * W1);

            graph.removeEdge("did:key:t4", "did:mesh:beta");
            graph.clearEdgesFrom("did:mesh:beta");
            double W2 = graph.totalOutgoingWeight("did:key:t4");
            graph.addInteraction("did:key:t4", "did:mesh:beta", 0.3 * W2);

            var matrix = graph.normalizedMatrix();
            double share = matrix.get("did:key:t4").getOrDefault("did:mesh:beta", 0.0);
            assertThat(share).isCloseTo(0.3 / 1.3, offset(0.001));
        }
    }

    @Nested
    class FederationGraphBuilderIntegration {

        @Test
        void builder_produces_foreign_dids_with_nonzero_trust_after_eigentrust() {
            var graph = buildLocalGraph();
            var fedState = activeStateWithCredential("mesh-beta", 0.3,
                    Map.of("did:key:foreign1", 0.6, "did:key:foreign2", 0.4));
            var networkTrust = Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                    "did:key:local1", 0.5, "did:key:local2", 0.3);

            var builder = new FederationGraphBuilder();
            builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);

            var ntp = new NetworkTrustProjection();
            var globalTrust = ntp.computeGlobalTrust(graph,
                    Set.of("did:key:t4a", "did:key:t4b"));
            assertThat(globalTrust.getOrDefault("did:key:foreign1", 0.0)).isGreaterThan(0.0);
            assertThat(globalTrust.getOrDefault("did:key:foreign2", 0.0)).isGreaterThan(0.0);
        }

        @Test
        void foreign_did_with_higher_credential_score_gets_more_trust() {
            var graph = buildLocalGraph();
            var fedState = activeStateWithCredential("mesh-beta", 0.3,
                    Map.of("did:key:high", 0.9, "did:key:low", 0.1));
            var networkTrust = Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                    "did:key:local1", 0.5, "did:key:local2", 0.3);

            var builder = new FederationGraphBuilder();
            builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);

            var ntp = new NetworkTrustProjection();
            var globalTrust = ntp.computeGlobalTrust(graph,
                    Set.of("did:key:t4a", "did:key:t4b"));
            assertThat(globalTrust.get("did:key:high"))
                    .isGreaterThan(globalTrust.get("did:key:low"));
        }

        @Test
        void expired_credential_produces_no_edges() {
            var graph = buildLocalGraph();
            int nodeBefore = graph.nodeCount();
            var fedState = new FederationState();
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.OFFER_SENT);
            record.transitionTo(FederationStatus.ACTIVE);
            record.setLatestCredential(new FederationCredential(
                    Map.of("did:key:foreign1", 0.5), Map.of(),
                    1, 1.0, 1L, 1L,
                    MerkleHash.genesis(), List.of(), List.of(), List.of()));
            fedState.addFederation(record);
            var networkTrust = Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                    "did:key:local1", 0.5, "did:key:local2", 0.3);

            var builder = new FederationGraphBuilder();
            builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);
            assertThat(graph.nodeCount()).isEqualTo(nodeBefore);
        }

        @Test
        void revoking_federation_produces_no_edges() {
            var graph = buildLocalGraph();
            int nodeBefore = graph.nodeCount();
            var fedState = activeStateWithCredential("mesh-beta", 0.3,
                    Map.of("did:key:foreign1", 0.5));
            fedState.federation("mesh-beta").transitionTo(FederationStatus.REVOKING);
            var networkTrust = Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                    "did:key:local1", 0.5, "did:key:local2", 0.3);

            var builder = new FederationGraphBuilder();
            builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);
            assertThat(graph.nodeCount()).isEqualTo(nodeBefore);
        }

        @Test
        void multi_federation_each_anchor_gets_diluted_share() {
            var graph = buildLocalGraph();
            var fedState = new FederationState();
            addActiveFederation(fedState, "mesh-alpha", 0.15,
                    Map.of("did:key:alpha1", 0.5));
            addActiveFederation(fedState, "mesh-beta", 0.15,
                    Map.of("did:key:beta1", 0.5));
            var networkTrust = Map.of("did:key:t4a", 0.96, "did:key:t4b", 0.97,
                    "did:key:local1", 0.5, "did:key:local2", 0.3);

            var builder = new FederationGraphBuilder();
            builder.buildFederationEdges(graph, fedState, null, tierConfig, networkTrust);

            var matrix = graph.normalizedMatrix();
            double alphaShare = matrix.get("did:key:t4a").getOrDefault("did:mesh:mesh-alpha", 0.0);
            double betaShare = matrix.get("did:key:t4a").getOrDefault("did:mesh:mesh-beta", 0.0);
            assertThat(alphaShare).isCloseTo(betaShare, offset(0.001));
            assertThat(alphaShare).isCloseTo(0.15 / (1 + 0.15 + 0.15), offset(0.01));
        }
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

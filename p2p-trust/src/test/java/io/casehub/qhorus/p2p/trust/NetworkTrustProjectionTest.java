package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class NetworkTrustProjectionTest {

    private final NetworkTrustProjection projection = new NetworkTrustProjection();

    @Test
    void honestTriangleConverges() {
        var graph = new InteractionGraph();
        graph.addInteraction("A", "B", 1.0);
        graph.addInteraction("B", "C", 1.0);
        graph.addInteraction("C", "A", 1.0);

        Map<String, Double> trust = projection.computeGlobalTrust(graph);

        assertThat(trust.get("A")).isGreaterThan(0.0);
        assertThat(trust.get("B")).isGreaterThan(0.0);
        assertThat(trust.get("C")).isGreaterThan(0.0);
        // Symmetric topology → equal trust
        assertThat(trust.get("A")).isCloseTo(trust.get("B"), org.assertj.core.data.Offset.offset(0.01));
        assertThat(trust.get("B")).isCloseTo(trust.get("C"), org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void sybilRingIsolation() {
        var graph = new InteractionGraph();
        // Honest triangle
        graph.addInteraction("H1", "H2", 1.0);
        graph.addInteraction("H2", "H3", 1.0);
        graph.addInteraction("H3", "H1", 1.0);

        // Sybil ring — no cross-edges to honest network
        graph.addInteraction("S1", "S2", 1.0);
        graph.addInteraction("S2", "S3", 1.0);
        graph.addInteraction("S3", "S4", 1.0);
        graph.addInteraction("S4", "S1", 1.0);

        // Seed peers anchor trust in the honest network
        Map<String, Double> trust = projection.computeGlobalTrust(graph,
            Set.of("H1", "H2", "H3"));

        double honestAvg = (trust.get("H1") + trust.get("H2") + trust.get("H3")) / 3;
        double sybilAvg = (trust.get("S1") + trust.get("S2") + trust.get("S3") + trust.get("S4")) / 4;

        // With seed peers in honest network, sybils get minimal trust
        assertThat(honestAvg).isGreaterThan(sybilAvg);
        assertThat(sybilAvg).isLessThan(0.1);
    }

    @Test
    void sybilWithOneAttackEdge() {
        var graph = new InteractionGraph();
        // Honest triangle with internal cross-reinforcement
        graph.addInteraction("H1", "H2", 1.0);
        graph.addInteraction("H2", "H1", 1.0);
        graph.addInteraction("H2", "H3", 1.0);
        graph.addInteraction("H3", "H2", 1.0);
        graph.addInteraction("H3", "H1", 1.0);
        graph.addInteraction("H1", "H3", 1.0);

        // Sybil ring
        graph.addInteraction("S1", "S2", 1.0);
        graph.addInteraction("S2", "S3", 1.0);
        graph.addInteraction("S3", "S1", 1.0);

        // One attack edge: H1 trusts S1 (but S1 doesn't trust back into honest)
        graph.addInteraction("H1", "S1", 0.5);

        Map<String, Double> trust = projection.computeGlobalTrust(graph,
            Set.of("H1", "H2", "H3"));

        double honestMin = Math.min(trust.get("H1"),
                           Math.min(trust.get("H2"), trust.get("H3")));
        double sybilMax = Math.max(trust.get("S1"),
                          Math.max(trust.get("S2"), trust.get("S3")));

        // Sybils get minimal trust — only what leaks through the single attack edge
        assertThat(sybilMax).isLessThan(honestMin);
    }

    @Test
    void convergenceIsDeterministic() {
        var graph = new InteractionGraph();
        graph.addInteraction("A", "B", 1.0);
        graph.addInteraction("B", "A", 1.0);
        graph.addInteraction("B", "C", 0.5);

        Map<String, Double> trust1 = projection.computeGlobalTrust(graph);
        Map<String, Double> trust2 = projection.computeGlobalTrust(graph);

        for (String node : graph.nodes()) {
            assertThat(trust1.get(node)).isEqualTo(trust2.get(node));
        }
    }

    @Test
    void emptyGraphReturnsEmpty() {
        var graph = new InteractionGraph();
        Map<String, Double> trust = projection.computeGlobalTrust(graph);
        assertThat(trust).isEmpty();
    }

    @Test
    void starTopologyConcentratesTrustAtHub() {
        var graph = new InteractionGraph();
        // A is the hub — everyone trusts A
        graph.addInteraction("B", "A", 1.0);
        graph.addInteraction("C", "A", 1.0);
        graph.addInteraction("D", "A", 1.0);
        // A trusts B
        graph.addInteraction("A", "B", 1.0);

        Map<String, Double> trust = projection.computeGlobalTrust(graph);

        assertThat(trust.get("A")).isGreaterThan(trust.get("C"));
        assertThat(trust.get("A")).isGreaterThan(trust.get("D"));
    }
}

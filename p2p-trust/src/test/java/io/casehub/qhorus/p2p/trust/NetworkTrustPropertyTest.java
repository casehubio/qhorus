package io.casehub.qhorus.p2p.trust;

import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class NetworkTrustPropertyTest {

    private final NetworkTrustProjection projection = new NetworkTrustProjection();

    @Property(tries = 50)
    void convergenceOnRandomGraphs(
            @ForAll @IntRange(min = 3, max = 20) int nodeCount,
            @ForAll @IntRange(min = 3, max = 50) int edgeCount) {
        var graph = new InteractionGraph();
        var random = new java.util.Random(nodeCount * 1000L + edgeCount);
        for (int i = 0; i < edgeCount; i++) {
            int from = random.nextInt(nodeCount);
            int to = random.nextInt(nodeCount);
            if (from != to) {
                graph.addInteraction("N" + from, "N" + to,
                    0.1 + random.nextDouble() * 2.0);
            }
        }

        Map<String, Double> trust = projection.computeGlobalTrust(graph);

        // All trust values should be non-negative and sum to ~1
        double sum = trust.values().stream().mapToDouble(Double::doubleValue).sum();
        if (!trust.isEmpty()) {
            assertThat(sum).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.01));
            for (double v : trust.values()) {
                assertThat(v).isGreaterThanOrEqualTo(0.0);
            }
        }
    }

    @Property(tries = 30)
    void sybilClusterGetsLessTrustThanHonest(
            @ForAll @IntRange(min = 3, max = 8) int honestCount,
            @ForAll @IntRange(min = 3, max = 8) int sybilCount) {
        var graph = new InteractionGraph();
        var random = new java.util.Random(honestCount * 100L + sybilCount);

        // Build connected honest subgraph — cycle guarantees connectivity
        for (int i = 0; i < honestCount; i++) {
            graph.addInteraction("H" + i, "H" + ((i + 1) % honestCount), 1.0);
            graph.addInteraction("H" + ((i + 1) % honestCount), "H" + i, 1.0);
        }
        // Add random extra edges for density
        for (int i = 0; i < honestCount; i++) {
            for (int j = i + 2; j < honestCount; j++) {
                if (random.nextDouble() < 0.4) {
                    graph.addInteraction("H" + i, "H" + j, 1.0);
                    graph.addInteraction("H" + j, "H" + i, 1.0);
                }
            }
        }

        // Build sybil ring
        for (int i = 0; i < sybilCount; i++) {
            graph.addInteraction("S" + i, "S" + ((i + 1) % sybilCount), 1.0);
        }

        // One weak attack edge
        graph.addInteraction("H0", "S0", 0.1);

        Set<String> seeds = new HashSet<>();
        for (int i = 0; i < honestCount; i++) seeds.add("H" + i);

        Map<String, Double> trust = projection.computeGlobalTrust(graph, seeds);

        double honestAvg = 0;
        for (int i = 0; i < honestCount; i++) {
            honestAvg += trust.getOrDefault("H" + i, 0.0);
        }
        honestAvg /= honestCount;

        double sybilAvg = 0;
        for (int i = 0; i < sybilCount; i++) {
            sybilAvg += trust.getOrDefault("S" + i, 0.0);
        }
        sybilAvg /= sybilCount;

        // Honest nodes should have higher average trust than sybil nodes
        assertThat(honestAvg).isGreaterThan(sybilAvg);
    }
}

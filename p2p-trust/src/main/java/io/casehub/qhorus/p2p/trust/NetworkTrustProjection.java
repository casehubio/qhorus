package io.casehub.qhorus.p2p.trust;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * EigenTrust-style iterative trust propagation. Each DID's global trust
 * is the weighted sum of local trust assessments, weighted by the
 * assessor's own global trust — recursively until convergence.
 */
public class NetworkTrustProjection {

    private static final int MAX_ITERATIONS = 20;
    private static final double CONVERGENCE_THRESHOLD = 1e-6;

    private static final double ALPHA = 0.15;

    public Map<String, Double> computeGlobalTrust(InteractionGraph graph) {
        return computeGlobalTrust(graph, Set.of());
    }

    public Map<String, Double> computeGlobalTrust(InteractionGraph graph,
                                                   Set<String> seedPeers) {
        Set<String> nodes = graph.nodes();
        int n = nodes.size();
        if (n == 0) return Map.of();

        Map<String, Map<String, Double>> matrix = graph.normalizedMatrix();

        Map<String, Double> seed = new HashMap<>();
        if (seedPeers.isEmpty()) {
            double uniform = 1.0 / n;
            for (String node : nodes) seed.put(node, uniform);
        } else {
            double seedShare = 1.0 / seedPeers.size();
            for (String node : nodes) {
                seed.put(node, seedPeers.contains(node) ? seedShare : 0.0);
            }
        }

        Map<String, Double> trust = new HashMap<>(seed);

        for (int iter = 0; iter < MAX_ITERATIONS; iter++) {
            Map<String, Double> next = new HashMap<>();
            for (String node : nodes) next.put(node, 0.0);

            for (var entry : matrix.entrySet()) {
                String from = entry.getKey();
                double fromTrust = trust.getOrDefault(from, 0.0);
                for (var edge : entry.getValue().entrySet()) {
                    String to = edge.getKey();
                    double weight = edge.getValue();
                    next.merge(to, fromTrust * weight, Double::sum);
                }
            }

            for (String node : nodes) {
                double propagated = next.getOrDefault(node, 0.0);
                double seeded = seed.getOrDefault(node, 0.0);
                next.put(node, (1 - ALPHA) * propagated + ALPHA * seeded);
            }

            double norm = next.values().stream().mapToDouble(Double::doubleValue).sum();
            if (norm > 0) {
                for (String node : nodes) {
                    next.put(node, next.getOrDefault(node, 0.0) / norm);
                }
            }

            double delta = 0;
            for (String node : nodes) {
                delta += Math.abs(next.getOrDefault(node, 0.0) - trust.getOrDefault(node, 0.0));
            }

            trust = next;
            if (delta < CONVERGENCE_THRESHOLD) break;
        }

        return Map.copyOf(trust);
    }
}

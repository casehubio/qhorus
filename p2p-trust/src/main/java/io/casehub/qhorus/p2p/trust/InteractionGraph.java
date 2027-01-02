package io.casehub.qhorus.p2p.trust;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class InteractionGraph {

    private final Map<String, Map<String, Double>> edges = new HashMap<>();
    private final Set<String> nodes = new HashSet<>();

    public void addInteraction(String from, String to, double localTrust) {
        nodes.add(from);
        nodes.add(to);
        edges.computeIfAbsent(from, k -> new HashMap<>())
             .merge(to, localTrust, Double::sum);
    }

    public Set<String> nodes() {
        return Set.copyOf(nodes);
    }

    public Map<String, Double> outEdges(String did) {
        return edges.getOrDefault(did, Map.of());
    }

    public int nodeCount() {
        return nodes.size();
    }


    public double totalOutgoingWeight(String did) {
        return edges.getOrDefault(did, Map.of()).values().stream()
                    .mapToDouble(Double::doubleValue).sum();
    }


    public void removeNode(String did) {
        nodes.remove(did);
        edges.remove(did);
        for (Map<String, Double> outgoing : edges.values()) {
            outgoing.remove(did);
        }
    }


    public void removeEdge(String from, String to) {
        var outgoing = edges.get(from);
        if (outgoing != null) {
            outgoing.remove(to);
        }
    }


    public void clearEdgesFrom(String did) {
        edges.remove(did);
    }

    public Map<String, Map<String, Double>> normalizedMatrix() {
        var normalized = new HashMap<String, Map<String, Double>>();
        for (var entry : edges.entrySet()) {
            String from = entry.getKey();
            Map<String, Double> neighbors = entry.getValue();
            double sum = neighbors.values().stream().mapToDouble(Double::doubleValue).sum();
            if (sum <= 0) continue;
            var row = new HashMap<String, Double>();
            for (var neighbor : neighbors.entrySet()) {
                row.put(neighbor.getKey(), neighbor.getValue() / sum);
            }
            normalized.put(from, row);
        }
        return normalized;
    }
}

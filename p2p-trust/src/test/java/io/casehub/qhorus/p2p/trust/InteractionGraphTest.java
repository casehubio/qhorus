package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InteractionGraphTest {

    @Test
    void totalOutgoingWeight_returns_zero_for_did_not_in_graph() {
        var graph = new InteractionGraph();
        assertThat(graph.totalOutgoingWeight("did:key:unknown")).isEqualTo(0.0);
    }

    @Test
    void totalOutgoingWeight_returns_zero_for_did_with_no_outgoing_edges() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:sink", 1.0);
        assertThat(graph.totalOutgoingWeight("did:key:sink")).isEqualTo(0.0);
    }

    @Test
    void totalOutgoingWeight_sums_all_outgoing_edge_weights() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.addInteraction("did:key:a", "did:key:c", 2.5);
        graph.addInteraction("did:key:a", "did:key:d", 0.5);
        assertThat(graph.totalOutgoingWeight("did:key:a")).isEqualTo(4.0);
    }

    @Test
    void totalOutgoingWeight_reflects_accumulated_weight_from_repeated_addInteraction() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.addInteraction("did:key:a", "did:key:b", 2.0);
        assertThat(graph.totalOutgoingWeight("did:key:a")).isEqualTo(3.0);
    }

    @Test
    void totalOutgoingWeight_consistent_with_normalizedMatrix_row_sum() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 3.0);
        graph.addInteraction("did:key:a", "did:key:c", 7.0);
        double preNormSum = graph.totalOutgoingWeight("did:key:a");
        assertThat(preNormSum).isEqualTo(10.0);
        var matrix = graph.normalizedMatrix();
        double postNormSum = matrix.get("did:key:a").values().stream()
                .mapToDouble(Double::doubleValue).sum();
        assertThat(postNormSum).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void removeNode_removes_node_and_all_edges_to_and_from_it() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.addInteraction("did:key:b", "did:key:c", 2.0);
        graph.addInteraction("did:key:c", "did:key:b", 0.5);
        graph.removeNode("did:key:b");
        assertThat(graph.nodes()).doesNotContain("did:key:b");
        assertThat(graph.outEdges("did:key:a")).isEmpty();
        assertThat(graph.outEdges("did:key:c")).isEmpty();
    }

    @Test
    void removeEdge_removes_single_directed_edge_retains_nodes() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.addInteraction("did:key:a", "did:key:c", 2.0);
        graph.removeEdge("did:key:a", "did:key:b");
        assertThat(graph.outEdges("did:key:a")).containsOnlyKeys("did:key:c");
        assertThat(graph.nodes()).contains("did:key:a", "did:key:b", "did:key:c");
    }

    @Test
    void clearEdgesFrom_removes_all_outgoing_edges_retains_node() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.addInteraction("did:key:a", "did:key:c", 2.0);
        graph.clearEdgesFrom("did:key:a");
        assertThat(graph.outEdges("did:key:a")).isEmpty();
        assertThat(graph.nodes()).contains("did:key:a");
    }

    @Test
    void removeNode_on_nonexistent_did_is_noop() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.removeNode("did:key:unknown");
        assertThat(graph.nodeCount()).isEqualTo(2);
    }

    @Test
    void removeEdge_on_nonexistent_edge_is_noop() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.removeEdge("did:key:a", "did:key:c");
        assertThat(graph.outEdges("did:key:a")).containsOnlyKeys("did:key:b");
    }

    @Test
    void clearEdgesFrom_on_nonexistent_did_is_noop() {
        var graph = new InteractionGraph();
        graph.addInteraction("did:key:a", "did:key:b", 1.0);
        graph.clearEdgesFrom("did:key:unknown");
        assertThat(graph.nodeCount()).isEqualTo(2);
    }
}

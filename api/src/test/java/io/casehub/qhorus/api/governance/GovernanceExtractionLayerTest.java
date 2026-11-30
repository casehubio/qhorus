package io.casehub.qhorus.api.governance;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class GovernanceExtractionLayerTest {

    @Test
    void fromCsv_singleLayer() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("MCP_STRUCTURED");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void fromCsv_emptyString_returnsEmptySet() {
        assertThat(GovernanceExtractionLayer.fromCsv("")).isEmpty();
        assertThat(GovernanceExtractionLayer.fromCsv(null)).isEmpty();
    }

    @Test
    void fromCsv_unknownLayerSkipped() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("MCP_STRUCTURED,FUTURE_LAYER");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void fromCsv_whitespaceHandling() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv(" MCP_STRUCTURED , ");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void toCsv_roundTrips() {
        Set<GovernanceExtractionLayer> layers = Set.of(GovernanceExtractionLayer.MCP_STRUCTURED);
        String csv = GovernanceExtractionLayer.toCsv(layers);
        assertThat(csv).isEqualTo("MCP_STRUCTURED");
        assertThat(GovernanceExtractionLayer.fromCsv(csv)).isEqualTo(layers);
    }

    @Test
    void toCsv_emptySet_returnsEmptyString() {
        assertThat(GovernanceExtractionLayer.toCsv(Set.of())).isEmpty();
        assertThat(GovernanceExtractionLayer.toCsv(null)).isEmpty();
    }

    @Test
    void fromCsv_corpusMatch() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("CORPUS_MATCH");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.CORPUS_MATCH);
    }

    @Test
    void fromCsv_nlpAudit() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("NLP_AUDIT");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.NLP_AUDIT);
    }

    @Test
    void fromCsv_multipleLayers() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("MCP_STRUCTURED,CORPUS_MATCH");
        assertThat(layers).containsExactlyInAnyOrder(
                GovernanceExtractionLayer.MCP_STRUCTURED,
                GovernanceExtractionLayer.CORPUS_MATCH);
    }

    @Test
    void toCsv_allLayers_sorted() {
        Set<GovernanceExtractionLayer> layers = java.util.EnumSet.allOf(GovernanceExtractionLayer.class);
        String                         csv    = GovernanceExtractionLayer.toCsv(layers);
        assertThat(csv).isEqualTo("MCP_STRUCTURED,NLP_AUDIT,CORPUS_MATCH");
    }


}

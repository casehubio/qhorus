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
}

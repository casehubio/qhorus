package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GovernanceLayerResolverTest {

    @Test
    void resolve_emptyWhenNullChannel() {
        assertThat(GovernanceLayerResolver.resolve(null)).isEmpty();
    }

    @Test
    void resolve_emptyWhenNoPolicyOverrides() {
        Channel ch = Channel.builder("test").build();
        assertThat(GovernanceLayerResolver.resolve(ch)).isEmpty();
    }

    @Test
    void resolve_emptyWhenKeyAbsent() {
        Channel ch = Channel.builder("test")
                .policyOverrides(Map.of("other-key", "value"))
                .build();
        assertThat(GovernanceLayerResolver.resolve(ch)).isEmpty();
    }

    @Test
    void resolve_parsesCSV() {
        Channel ch = Channel.builder("test")
                .policyOverrides(Map.of("governance-layers", "MCP_STRUCTURED"))
                .build();
        assertThat(GovernanceLayerResolver.resolve(ch))
                .containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void resolve_ignoresUnknownLayers() {
        Channel ch = Channel.builder("test")
                .policyOverrides(Map.of("governance-layers", "MCP_STRUCTURED,FUTURE"))
                .build();
        assertThat(GovernanceLayerResolver.resolve(ch))
                .containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }
}

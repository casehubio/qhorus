package io.casehub.qhorus.examples.playbook;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.spi.agents.AgentsApi;
import io.casehub.qhorus.api.spi.audit.AuditApi;
import io.casehub.qhorus.api.spi.channels.ChannelsApi;
import io.casehub.qhorus.api.spi.compliance.ComplianceApi;
import io.casehub.qhorus.api.spi.data.DataApi;
import io.casehub.qhorus.api.spi.governance.GovernanceApi;
import io.casehub.qhorus.api.spi.messaging.MessagingApi;
import io.casehub.qhorus.graphql.governance.CorpusExpansionMcpService;
import io.casehub.qhorus.mesh.MeshApi;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PlaybookStepShapeTest {

    private static final List<Class<?>> DOMAINS = List.of(
            ChannelsApi.class, MessagingApi.class, AgentsApi.class,
            AuditApi.class, DataApi.class, GovernanceApi.class,
            ComplianceApi.class,
            CorpusExpansionMcpService.class, MeshApi.class);

    private Stream<Method> toolMethods() {
        return DOMAINS.stream()
                .flatMap(c -> Arrays.stream(c.getMethods()))
                .filter(m -> m.isAnnotationPresent(PlatformQuery.class)
                           || m.isAnnotationPresent(PlatformMutation.class));
    }

    private Set<String> stepNames() {
        return toolMethods()
                .filter(m -> m.isAnnotationPresent(GeneratePlugin.class))
                .map(m -> m.getAnnotation(GeneratePlugin.class).name())
                .collect(Collectors.toSet());
    }

    private Set<String> excludedNames() {
        return toolMethods()
                .filter(m -> m.isAnnotationPresent(GeneratePlugin.class))
                .filter(m -> m.getAnnotation(GeneratePlugin.class).exclude())
                .map(m -> m.getAnnotation(GeneratePlugin.class).name())
                .collect(Collectors.toSet());
    }

    @Test
    void allToolMethodsAnnotated() {
        toolMethods().forEach(m ->
                assertThat(m.isAnnotationPresent(GeneratePlugin.class))
                        .as("Missing @GeneratePlugin on %s.%s", m.getDeclaringClass().getSimpleName(), m.getName())
                        .isTrue());
    }

    @Test
    void corpusExpansionStepsPresent() {
        Set<String> names = stepNames();
        assertThat(names).contains(
                "qhorus.list-unmatched-messages", "qhorus.suggest-template",
                "qhorus.stage-candidate", "qhorus.validate-candidates",
                "qhorus.approve-candidate", "qhorus.approve-validated",
                "qhorus.reject-candidate", "qhorus.deactivate-candidate",
                "qhorus.list-candidates");
    }

    @Test
    void channelStepsPresent() {
        Set<String> names = stepNames();
        assertThat(names).contains(
                "qhorus.create-channel", "qhorus.set-enforcement-mode",
                "qhorus.set-channel-protocols", "qhorus.register-watchdog",
                "qhorus.create-space", "qhorus.join-channel");
    }

    @Test
    void messagingStepsPresent() {
        Set<String> names = stepNames();
        assertThat(names).contains(
                "qhorus.dispatch-message", "qhorus.wait-for-reply",
                "qhorus.request-approval");
    }

    @Test
    void excludedToolsMarked() {
        Set<String> excluded = excludedNames();
        assertThat(excluded).containsExactlyInAnyOrder(
                "qhorus.protocols", "qhorus.channel-protocols",
                "qhorus.channel-enforcement", "qhorus.channel-participation-policy",
                "qhorus.channel-policy-overrides", "qhorus.routing-config",
                "qhorus.routing-candidates", "qhorus.projections",
                "qhorus.redistribution-threshold", "qhorus.routing-capacity-threshold",
                "qhorus.message-delivery-status", "qhorus.backends",
                "qhorus.reactions", "qhorus.reactions-batch",
                "qhorus.presence", "qhorus.channel-presence",
                "qhorus.rendered-causal-graph", "qhorus.telemetry-summary",
                "qhorus.artefact-refs", "qhorus.is-gc-eligible",
                "qhorus.governance-corpus-stats", "qhorus.get-governance-layers");
    }

    @Test
    void agentStepsHaveExplicitNames() {
        Set<String> names = stepNames();
        assertThat(names).contains("qhorus.register-agent", "qhorus.deregister-agent");
        assertThat(names).doesNotContain("qhorus.register", "qhorus.deregister");
    }

    @Test
    void meshStepsPresent() {
        Set<String> names = stepNames();
        assertThat(names).contains(
                "qhorus.mesh-register", "qhorus.mesh-send-message",
                "qhorus.mesh-create-channel");
    }

    @Test
    void dataStepsPresent() {
        Set<String> names = stepNames();
        assertThat(names).contains(
                "qhorus.share-artefact", "qhorus.begin-artefact",
                "qhorus.append-chunk", "qhorus.finalize-artefact");
    }

    @Test
    void noNameCollisions() {
        List<String> allNames = toolMethods()
                .filter(m -> m.isAnnotationPresent(GeneratePlugin.class))
                .map(m -> m.getAnnotation(GeneratePlugin.class).name())
                .toList();
        Set<String> unique = Set.copyOf(allNames);
        assertThat(allNames).as("Name collisions detected").hasSameSizeAs(unique);
    }
}

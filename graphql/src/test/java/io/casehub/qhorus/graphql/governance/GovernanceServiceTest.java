package io.casehub.qhorus.graphql.governance;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceLedgerMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.CommitmentPage;
import io.casehub.qhorus.api.message.CommitmentQuery;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.store.CommitmentReader;
import io.casehub.qhorus.api.store.WatchdogStore;
import io.casehub.qhorus.api.store.query.WatchdogQuery;
import io.casehub.qhorus.api.watchdog.Watchdog;
import io.casehub.qhorus.api.watchdog.WatchdogConditionType;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GovernanceServiceTest {

    private GovernanceService            service;
    private CommitmentReader             commitmentReader;
    private WatchdogStore                watchdogStore;
    private GovernanceActMatchingService matchingService;
    private GovernanceActCatalogue       catalogue;
    private InMemoryTemplateRegistry      templateRegistry;
    private GovernanceMatchReader        matchReader;
    private CurrentPrincipal             currentPrincipal;

    @BeforeEach
    void setUp() {
        commitmentReader = mock(CommitmentReader.class);
        watchdogStore    = mock(WatchdogStore.class);
        matchingService  = mock(GovernanceActMatchingService.class);
        catalogue        = mock(GovernanceActCatalogue.class);
        templateRegistry = mock(InMemoryTemplateRegistry.class);
        matchReader      = mock(GovernanceMatchReader.class);
        currentPrincipal = mock(CurrentPrincipal.class);
        when(currentPrincipal.tenancyId()).thenReturn("DEFAULT");
        service = new GovernanceService(commitmentReader, watchdogStore,
                                        matchingService, catalogue, templateRegistry, matchReader, currentPrincipal,
                                        mock(io.casehub.qhorus.api.channel.ChannelManager.class),
                                        mock(io.casehub.qhorus.api.store.ChannelStore.class));
    }

    @Test
    void commitmentsReturnsOpenByDefault() {
        Commitment c = createCommitment(CommitmentState.OPEN);
        when(commitmentReader.findAllOpen()).thenReturn(List.of(c));

        CommitmentPage result = service.commitments(null);

        assertThat(result.items()).hasSize(1);
        assertThat(result.hasNext()).isFalse();
    }

    @Test
    void commitmentsFiltersByChannelAndState() {
        UUID       channelId = UUID.randomUUID();
        Commitment c         = createCommitment(CommitmentState.FULFILLED);
        when(commitmentReader.findByState(CommitmentState.FULFILLED, channelId)).thenReturn(List.of(c));

        var            query  = new CommitmentQuery(channelId, CommitmentState.FULFILLED, null, null, 0, 10, null);
        CommitmentPage result = service.commitments(query);

        assertThat(result.items()).hasSize(1);
    }

    @Test
    void commitmentsFiltersByObligor() {
        Commitment c = createCommitment(CommitmentState.OPEN);
        when(commitmentReader.findOpenByObligor("agent-1")).thenReturn(List.of(c));

        var            query  = new CommitmentQuery(null, null, "agent-1", null, null, null, null);
        CommitmentPage result = service.commitments(query);

        assertThat(result.items()).hasSize(1);
    }

    @Test
    void commitmentsAppliesPagination() {
        List<Commitment> many = List.of(
                createCommitment(CommitmentState.OPEN),
                createCommitment(CommitmentState.OPEN),
                createCommitment(CommitmentState.OPEN));
        when(commitmentReader.findAllOpen()).thenReturn(many);

        var            query  = new CommitmentQuery(null, null, null, null, 0, 2, null);
        CommitmentPage result = service.commitments(query);

        assertThat(result.items()).hasSize(2);
        assertThat(result.hasNext()).isTrue();
    }

    @Test
    void pendingCommitmentsReturnsAllOpen() {
        var c = createCommitment(CommitmentState.OPEN);
        when(commitmentReader.findAllOpen()).thenReturn(List.of(c));

        var result = service.pendingCommitments();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).state()).isEqualTo(CommitmentState.OPEN);
    }

    @Test
    void myCommitmentsFiltersByObligorRole() {
        UUID channelId = UUID.randomUUID();
        var  c         = createCommitment(CommitmentState.OPEN);
        when(commitmentReader.findOpenByObligor("agent-1", channelId)).thenReturn(List.of(c));

        var result = service.myCommitments(channelId, "agent-1", "obligor");

        assertThat(result).hasSize(1);
        verify(commitmentReader).findOpenByObligor("agent-1", channelId);
        verify(commitmentReader, never()).findOpenByRequester(any(), any());
    }

    @Test
    void myCommitmentsBothRoleMergesAndSorts() {
        UUID channelId = UUID.randomUUID();
        var  c1        = createCommitment(CommitmentState.OPEN);
        var  c2        = createCommitment(CommitmentState.OPEN);
        when(commitmentReader.findOpenByObligor("agent-1", channelId)).thenReturn(List.of(c1));
        when(commitmentReader.findOpenByRequester("agent-1", channelId)).thenReturn(List.of(c2));

        var result = service.myCommitments(channelId, "agent-1", null);

        assertThat(result).hasSize(2);
    }

    @Test
    void commitmentByCorrelationIdReturns() {
        var c = createCommitment(CommitmentState.FULFILLED);
        when(commitmentReader.findByCorrelationId("corr-1")).thenReturn(Optional.of(c));

        var result = service.commitment("corr-1");

        assertThat(result.state()).isEqualTo(CommitmentState.FULFILLED);
    }

    @Test
    void commitmentByCorrelationIdThrowsWhenNotFound() {
        when(commitmentReader.findByCorrelationId("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.commitment("missing"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void watchdogsReturnsAll() {
        var w = Watchdog.builder(WatchdogConditionType.BARRIER_STUCK, "ch-1")
                        .id(UUID.randomUUID()).notificationChannel("alerts")
                        .createdBy("admin").build();
        when(watchdogStore.scan(any(WatchdogQuery.class))).thenReturn(List.of(w));

        var result = service.watchdogs();

        assertThat(result).hasSize(1);
    }

    @Test
    void registerWatchdogDelegates() {
        var w = Watchdog.builder(WatchdogConditionType.AGENT_STALE, "*")
                        .id(UUID.randomUUID()).build();
        when(watchdogStore.put(any(Watchdog.class))).thenReturn(w);

        var result = service.registerWatchdog("AGENT_STALE", Optional.of("*"), Optional.of(300), Optional.empty(), Optional.empty(), Optional.of("alerts"), "admin", Optional.empty());

        assertThat(result).isNotNull();
        verify(watchdogStore).put(any(Watchdog.class));
    }

    @Test
    void deleteWatchdogReturnsTrueWhenFound() {
        UUID id = UUID.randomUUID();
        when(watchdogStore.find(id)).thenReturn(Optional.of(
                Watchdog.builder(WatchdogConditionType.BARRIER_STUCK, "*").id(id).build()));

        assertThat(service.deleteWatchdog(id)).isTrue();
        verify(watchdogStore).delete(id);
    }

    @Test
    void deleteWatchdogReturnsFalseWhenNotFound() {
        UUID id = UUID.randomUUID();
        when(watchdogStore.find(id)).thenReturn(Optional.empty());

        assertThat(service.deleteWatchdog(id)).isFalse();
        verify(watchdogStore, never()).delete(any());
    }

    // ── Governance act matching tools ──────────────────────────────────────

    @Test
    void governanceNamespacesReturnsSortedList() {
        when(templateRegistry.namespaces()).thenReturn(java.util.Set.of("governance:task", "governance:review"));
        when(templateRegistry.schemas("governance:task")).thenReturn(List.of(
                mock(io.casehub.template.registry.TemplateSchema.class)));
        when(templateRegistry.schemas("governance:review")).thenReturn(List.of(
                mock(io.casehub.template.registry.TemplateSchema.class),
                mock(io.casehub.template.registry.TemplateSchema.class)));

        var result = service.governanceNamespaces();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).namespace()).isEqualTo("governance:review");
        assertThat(result.get(0).templateCount()).isEqualTo(2);
        assertThat(result.get(1).namespace()).isEqualTo("governance:task");
        assertThat(result.get(1).templateCount()).isEqualTo(1);
    }

    @Test
    void matchGovernanceActReturnsMatched() {
        var matched = new GovernanceActMatch.Matched("governance:task", "assignment",
                                                     Map.of("assignee", "agent-1"), io.casehub.platform.api.nlp.ConfidenceScore.of(0.95));
        when(matchingService.match("I assign this to agent-1", MessageType.COMMAND)).thenReturn(matched);

        var result = service.matchGovernanceAct("I assign this to agent-1", Optional.of("COMMAND"));

        assertThat(result.outcome()).isEqualTo("matched");
        assertThat(result.namespace()).isEqualTo("governance:task");
        assertThat(result.templateName()).isEqualTo("assignment");
        assertThat(result.fields()).containsEntry("assignee", "agent-1");
        assertThat(result.score()).isEqualTo(0.95);
    }

    @Test
    void matchGovernanceActReturnsNearMiss() {
        var nearMiss = new GovernanceActMatch.NearMiss("governance:task", "assignment",
                                                       "I assign {task} to {assignee}");
        when(matchingService.match("assign stuff", null)).thenReturn(nearMiss);

        var result = service.matchGovernanceAct("assign stuff", Optional.empty());

        assertThat(result.outcome()).isEqualTo("near_miss");
        assertThat(result.suggestedFormat()).isEqualTo("I assign {task} to {assignee}");
    }

    @Test
    void matchGovernanceActReturnsUnmatched() {
        when(matchingService.match("hello world", null)).thenReturn(new GovernanceActMatch.Unmatched());

        var result = service.matchGovernanceAct("hello world", Optional.empty());

        assertThat(result.outcome()).isEqualTo("unmatched");
    }

    @Test
    void matchGovernanceActThrowsOnBlankContent() {
        assertThatThrownBy(() -> service.matchGovernanceAct("  ", Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void governanceMatchesDelegatesToReader() {
        UUID channelId = UUID.randomUUID();
        var match = new GovernanceLedgerMatch(UUID.randomUUID(), channelId, "COMMAND",
                                              "agent-1", "governance:task", "assignment", "{}", 0.9, Instant.now());
        when(matchReader.findGovernanceMatches(channelId, null, 50, "DEFAULT"))
                .thenReturn(List.of(match));

        var result = service.governanceMatches(channelId, Optional.empty(), Optional.empty());

        assertThat(result).hasSize(1);
        assertThat(result.get(0).templateNamespace()).isEqualTo("governance:task");
    }

    @Test
    void governanceMatchesRespectsLimitAndAfterSequence() {
        UUID channelId = UUID.randomUUID();
        when(matchReader.findGovernanceMatches(channelId, 10L, 5, "DEFAULT"))
                .thenReturn(List.of());

        var result = service.governanceMatches(channelId, Optional.of(10L), Optional.of(5));

        assertThat(result).isEmpty();
        verify(matchReader).findGovernanceMatches(channelId, 10L, 5, "DEFAULT");
    }

    @Test
    void governanceCorpusStatsAggregates() {
        when(templateRegistry.namespaces()).thenReturn(java.util.Set.of("governance:task"));
        var schema = mock(io.casehub.template.registry.TemplateSchema.class);
        when(schema.patterns()).thenReturn(List.of("pattern1", "pattern2"));
        when(templateRegistry.schemas("governance:task")).thenReturn(List.of(schema));

        var result = service.governanceCorpusStats();

        assertThat(result.namespaceCount()).isEqualTo(1);
        assertThat(result.templateCount()).isEqualTo(1);
        assertThat(result.patternCount()).isEqualTo(2);
        assertThat(result.namespaces()).hasSize(1);
    }


    private Commitment createCommitment(CommitmentState state) {
        return Commitment.builder()
                         .id(UUID.randomUUID())
                         .channelId(UUID.randomUUID())
                         .requester("requester")
                         .obligor("obligor")
                         .state(state)
                         .createdAt(Instant.now())
                         .build();
    }
}

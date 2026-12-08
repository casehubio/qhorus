package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.CaseFoldingTextNormaliser;
import io.casehub.platform.api.nlp.ConfidenceScore;
import io.casehub.platform.api.nlp.NormalisationChain;
import io.casehub.platform.api.nlp.TextNormaliser;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.api.governance.UnmatchedMessage;
import io.casehub.qhorus.api.message.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CorpusExpansionServiceTest {

    private GovernanceMatchReader                            matchReader;
    private io.casehub.qhorus.api.store.CorpusCandidateStore candidateStore;
    private GovernanceActMatchingService                     matchingService;
    private CorpusExpansionService                           service;

    private final Map<UUID, CorpusCandidate> storeData = new java.util.concurrent.ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        matchReader    = mock(GovernanceMatchReader.class);
        candidateStore = mock(io.casehub.qhorus.api.store.CorpusCandidateStore.class);
        when(candidateStore.put(any(CorpusCandidate.class))).thenAnswer(inv -> {
            CorpusCandidate c  = inv.getArgument(0);
            UUID            id = c.id() != null ? c.id() : UUID.randomUUID();
            CorpusCandidate stored = new CorpusCandidate(id, c.namespace(), c.templateName(),
                                                         c.pattern(), c.candidateType(), c.status(), c.variables(),
                                                         c.applicableTypes(), c.sourceMessageId(), c.createdBy(),
                                                         c.reviewedBy(), c.rejectionReason(), c.tenancyId(),
                                                         c.createdAt() != null ? c.createdAt() : Instant.now(), c.reviewedAt());
            storeData.put(id, stored);
            return stored;
        });
        when(candidateStore.find(any(UUID.class))).thenAnswer(inv -> {
            UUID id = inv.getArgument(0);
            return java.util.Optional.ofNullable(storeData.get(id));
        });
        matchingService = mock(GovernanceActMatchingService.class);
        TextNormaliser normaliser = new NormalisationChain(new WhitespaceTextNormaliser(), new CaseFoldingTextNormaliser());
        service         = new CorpusExpansionService(matchReader, candidateStore, matchingService, normaliser);
    }

    @Test
    void listUnmatched_deduplicatesByNormalisedContent() {
        when(matchReader.findUnmatchedMessages(any(), any(), anyInt(), anyString()))
                .thenReturn(List.of(
                        new UnmatchedMessage(UUID.randomUUID(), "Hello World", "COMMAND", UUID.randomUUID(), "agent-a", Instant.now(), 1),
                        new UnmatchedMessage(UUID.randomUUID(), "hello  world", "COMMAND", UUID.randomUUID(), "agent-b", Instant.now(), 1),
                        new UnmatchedMessage(UUID.randomUUID(), "different message", "COMMAND", UUID.randomUUID(), "agent-c", Instant.now(), 1)));

        var results = service.listUnmatched(null, null, 100, "default");

        assertThat(results).hasSize(2);
        var helloResult = results.stream().filter(r -> r.content().equalsIgnoreCase("hello world")).findFirst().orElseThrow();
        assertThat(helloResult.occurrenceCount()).isEqualTo(2);
    }

    @Test
    void listUnmatched_sortsByOccurrenceCountDescending() {
        when(matchReader.findUnmatchedMessages(any(), any(), anyInt(), anyString()))
                .thenReturn(List.of(
                        new UnmatchedMessage(UUID.randomUUID(), "rare message", "COMMAND", UUID.randomUUID(), "a", Instant.now(), 1),
                        new UnmatchedMessage(UUID.randomUUID(), "common message", "COMMAND", UUID.randomUUID(), "b", Instant.now(), 1),
                        new UnmatchedMessage(UUID.randomUUID(), "common message", "COMMAND", UUID.randomUUID(), "c", Instant.now(), 1),
                        new UnmatchedMessage(UUID.randomUUID(), "common message", "COMMAND", UUID.randomUUID(), "d", Instant.now(), 1)));

        var results = service.listUnmatched(null, null, 100, "default");

        assertThat(results).hasSize(2);
        assertThat(results.get(0).occurrenceCount()).isEqualTo(3);
        assertThat(results.get(1).occurrenceCount()).isEqualTo(1);
    }

    @Test
    void suggestTemplate_returnsMatched_whenContentMatchesExistingTemplate() {
        when(matchingService.match(anyString(), any(MessageType.class)))
                .thenReturn(new GovernanceActMatch.Matched("governance:task", "assignment",
                                                           Map.of("task", "bug-fix"), ConfidenceScore.of(1.0)));

        var result = service.suggestTemplate("assigning bug-fix to agent-alpha", MessageType.COMMAND);

        assertThat(result.outcome()).isEqualTo("matched");
        assertThat(result.namespace()).isEqualTo("governance:task");
        assertThat(result.templateName()).isEqualTo("assignment");
    }

    @Test
    void suggestTemplate_returnsNearMiss_whenPartialMatch() {
        when(matchingService.match(anyString(), any(MessageType.class)))
                .thenReturn(new GovernanceActMatch.NearMiss("governance:review", "vote",
                                                            "I ${decision} this ${subject}"));

        var result = service.suggestTemplate("I kinda approve this thing", MessageType.RESPONSE);

        assertThat(result.outcome()).isEqualTo("near_miss");
        assertThat(result.namespace()).isEqualTo("governance:review");
        assertThat(result.suggestedFormat()).isEqualTo("I ${decision} this ${subject}");
    }

    @Test
    void suggestTemplate_returnsNewTemplate_whenUnmatched() {
        when(matchingService.match(anyString(), any(MessageType.class)))
                .thenReturn(new GovernanceActMatch.Unmatched());
        when(matchingService.resolveNamespaces(any(MessageType.class)))
                .thenReturn(Set.of("governance:task", "governance:review"));

        var result = service.suggestTemplate("something entirely new", MessageType.COMMAND);

        assertThat(result.outcome()).isEqualTo("new_template");
        assertThat(result.namespace()).isNotBlank();
    }

    @Test
    void stageCandidate_persistsWithStagedStatus() {
        CorpusCandidate staged = service.stageCandidate("governance:task", "assignment",
                                                        "${agent} takes ${task}", CandidateType.PATTERN, null, List.of(), null, "agent-a", "default");

        assertThat(staged.status()).isEqualTo(CandidateStatus.STAGED);
        assertThat(staged.id()).isNotNull();
        assertThat(storeData).containsKey(staged.id());
    }
}

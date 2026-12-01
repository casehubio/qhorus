package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CandidateValidation;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CorpusCandidateValidatorTest {

    private InMemoryTemplateRegistry registry;
    private CorpusCandidateValidator validator;

    @BeforeEach
    void setUp() {
        registry = new InMemoryTemplateRegistry();
        InputStream is = getClass().getClassLoader()
                .getResourceAsStream("corpus/governance/task.corpus.yaml");
        registry.register(CorpusLoader.loadNamespace(is));
        validator = new CorpusCandidateValidator(0.8);
    }

    @Test
    void validate_passes_forValidPattern() {
        CorpusCandidate candidate = candidate("governance:task", "assignment",
                "${assignee}, please take on ${task} immediately",
                CandidateType.PATTERN, null);

        CandidateValidation result = validator.validate(candidate, registry);

        assertThat(result.passed()).isTrue();
    }

    @Test
    void validate_fails_forWeakPattern() {
        CorpusCandidate candidate = candidate("governance:task", "assignment",
                "${assignee} ${task}",
                CandidateType.PATTERN, null);

        CandidateValidation result = validator.validate(candidate, registry);

        assertThat(result.passed()).isFalse();
        assertThat(result.failureReason()).contains("literal anchor");
    }

    @Test
    void validateBatch_returnsPerCandidateResults() {
        List<CorpusCandidate> candidates = List.of(
                candidate("governance:task", "assignment",
                        "${assignee}, urgently handle ${task}", CandidateType.PATTERN, null),
                candidate("governance:task", "assignment",
                        "${assignee} ${task}", CandidateType.PATTERN, null));

        var results = validator.validateBatch(candidates, registry);

        assertThat(results).hasSize(2);
        assertThat(results.get(0).passed()).isTrue();
        assertThat(results.get(1).passed()).isFalse();
    }

    @Test
    void validate_passes_forNewNamespace() {
        CorpusCandidate candidate = candidate("governance:newdomain", "new_act",
                "introducing the concept of ${concept} to the team",
                CandidateType.NAMESPACE, null);

        CandidateValidation result = validator.validate(candidate, registry);

        assertThat(result.passed()).isTrue();
    }

    static CorpusCandidate candidate(String namespace, String templateName,
                                      String pattern, CandidateType type, String variables) {
        return new CorpusCandidate(UUID.randomUUID(), namespace, templateName,
                pattern, type, CandidateStatus.STAGED, variables, List.of(),
                null, "test-actor", null, null, "default", null, null);
    }
}

package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.ApprovalResult;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CandidateValidation;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateNamespace;
import io.casehub.template.registry.TemplateSchema;
import io.casehub.yaml.core.resolver.VariableConstraint;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class CorpusApprovalService {

    private final CorpusCandidateStore candidateStore;
    private final CorpusCandidateValidator validator;
    private final InMemoryTemplateRegistry registry;
    private final GovernanceActCatalogue catalogue;

    public CorpusApprovalService(CorpusCandidateStore candidateStore,
                                  CorpusCandidateValidator validator,
                                  InMemoryTemplateRegistry registry,
                                  GovernanceActCatalogue catalogue) {
        this.candidateStore = candidateStore;
        this.validator = validator;
        this.registry = registry;
        this.catalogue = catalogue;
    }

    public CorpusCandidate approve(UUID candidateId, String rationale, String reviewerId) {
        CorpusCandidate candidate = candidateStore.find(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("Candidate not found: " + candidateId));

        if (candidate.candidateType() == CandidateType.NAMESPACE && (rationale == null || rationale.isBlank())) {
            throw new IllegalArgumentException("NAMESPACE candidates require a rationale for approval");
        }

        CandidateValidation validation = validator.validate(candidate, registry);
        if (!validation.passed()) {
            throw new IllegalArgumentException("Validation failed: " + validation.failureReason());
        }

        CorpusCandidate approved = persist(candidate, CandidateStatus.APPROVED, reviewerId, null);
        hotLoad(candidate);
        registerCatalogue(candidate);
        return approved;
    }

    public ApprovalResult approveValidated(String namespace, String reviewerId) {
        List<CorpusCandidate> staged = candidateStore.findByNamespaceAndStatus(namespace, CandidateStatus.STAGED);
        List<CandidateValidation> initialResults = validator.validateBatch(staged, registry);

        List<UUID> approvedIds = new ArrayList<>();
        List<CandidateValidation> failures = new ArrayList<>();
        int skipped = 0;

        for (int i = 0; i < staged.size(); i++) {
            CandidateValidation initial = initialResults.get(i);
            if (!initial.passed()) {
                failures.add(initial);
                continue;
            }

            CorpusCandidate candidate = staged.get(i);
            CandidateValidation revalidation = validator.validate(candidate, registry);
            if (!revalidation.passed()) {
                failures.add(revalidation);
                skipped++;
                continue;
            }

            persist(candidate, CandidateStatus.APPROVED, reviewerId, null);
            hotLoad(candidate);
            registerCatalogue(candidate);
            approvedIds.add(candidate.id());
        }

        return new ApprovalResult(approvedIds.size(), skipped, approvedIds, failures);
    }

    public CorpusCandidate deactivate(UUID candidateId, String reviewerId) {
        CorpusCandidate candidate = candidateStore.find(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("Candidate not found: " + candidateId));

        CorpusCandidate deactivated = persist(candidate, CandidateStatus.DEACTIVATED, reviewerId, null);
        removeFromRegistry(candidate);
        return deactivated;
    }

    public CorpusCandidate reject(UUID candidateId, String reason, String reviewerId) {
        CorpusCandidate candidate = candidateStore.find(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("Candidate not found: " + candidateId));
        return persist(candidate, CandidateStatus.REJECTED, reviewerId, reason);
    }

    private CorpusCandidate persist(CorpusCandidate candidate, CandidateStatus newStatus,
                                     String reviewerId, String rejectionReason) {
        CorpusCandidate updated = new CorpusCandidate(candidate.id(), candidate.namespace(),
                candidate.templateName(), candidate.pattern(), candidate.candidateType(),
                newStatus, candidate.variables(), candidate.applicableTypes(),
                candidate.sourceMessageId(), candidate.createdBy(), reviewerId,
                rejectionReason, candidate.tenancyId(), candidate.createdAt(), Instant.now());
        return candidateStore.put(updated);
    }

    private void hotLoad(CorpusCandidate candidate) {
        Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
        String ns = candidate.namespace();

        if (registry.namespaces().contains(ns)) {
            for (TemplateSchema schema : registry.schemas(ns)) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                if (schema.templateName().equals(candidate.templateName())) {
                    patterns.add(candidate.pattern());
                }
                defs.put(schema.templateName(), new TemplateDefinition(schema.templateName(), patterns,
                        schema.variables(), null));
            }
        }

        if (!defs.containsKey(candidate.templateName())) {
            Map<String, VariableConstraint> vars = CorpusCandidateValidator.parseVariables(candidate.variables());
            defs.put(candidate.templateName(), new TemplateDefinition(
                    candidate.templateName(), List.of(candidate.pattern()), vars, null));
        }

        registry.replaceOrRegister(new TemplateNamespace(ns, defs, "en"));
    }

    private void registerCatalogue(CorpusCandidate candidate) {
        String qualifiedName = candidate.namespace() + ":" + candidate.templateName();
        if (catalogue.findByQualifiedName(qualifiedName).isEmpty()) {
            catalogue.register(new GovernanceActTemplate(candidate.namespace(),
                    candidate.templateName(), List.of(), candidate.applicableTypes()));
        }
    }

    private void removeFromRegistry(CorpusCandidate candidate) {
        String ns = candidate.namespace();
        if (!registry.namespaces().contains(ns)) return;

        Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
        boolean namespaceEmpty = true;

        for (TemplateSchema schema : registry.schemas(ns)) {
            if (schema.templateName().equals(candidate.templateName())) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                patterns.remove(candidate.pattern());
                if (patterns.isEmpty()) {
                    catalogue.deregister(ns + ":" + candidate.templateName());
                    continue;
                }
                defs.put(schema.templateName(), new TemplateDefinition(schema.templateName(), patterns,
                        schema.variables(), null));
            } else {
                defs.put(schema.templateName(), new TemplateDefinition(schema.templateName(), schema.patterns(),
                        schema.variables(), null));
            }
            namespaceEmpty = false;
        }

        if (namespaceEmpty || defs.isEmpty()) {
            registry.deregister(ns);
            for (var template : catalogue.findByNamespace(ns)) {
                catalogue.deregister(template.qualifiedName());
            }
        } else {
            registry.replaceOrRegister(new TemplateNamespace(ns, defs, "en"));
        }
    }
}

package io.casehub.qhorus.graphql.governance;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.governance.ApprovalResult;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CandidateValidation;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.TemplateSuggestion;
import io.casehub.qhorus.api.governance.UnmatchedMessage;
import io.casehub.qhorus.api.governance.ValidationReport;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.governance.CorpusApprovalService;
import io.casehub.qhorus.runtime.governance.CorpusCandidateValidator;
import io.casehub.qhorus.runtime.governance.CorpusExpansionService;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@McpDomain(value = "qhorus/corpus-expansion", app = "qhorus",
           summary = "Governance corpus expansion — discover, validate, stage, approve patterns")
public class CorpusExpansionMcpService {

    @Inject CorpusExpansionService expansionService;
    @Inject CorpusCandidateValidator validator;
    @Inject CorpusApprovalService approvalService;
    @Inject CorpusCandidateStore candidateStore;
    @Inject InMemoryTemplateRegistry registry;
    @Inject CurrentPrincipal currentPrincipal;

    @GeneratePlugin(name = "qhorus.list-unmatched-messages",
                    description = "Discover unmatched messages from the normative ledger — deduped by content, ordered by frequency")
    @PlatformQuery("List unmatched messages from the normative ledger — deduped by content, ordered by frequency")
    public List<UnmatchedMessage> listUnmatchedMessages(Optional<UUID> channelId,
                                                         Optional<Long> afterEntryId,
                                                         Optional<Integer> limit) {
        return expansionService.listUnmatched(channelId.orElse(null), afterEntryId.orElse(null),
                limit.orElse(50), currentPrincipal.tenancyId());
    }

    @GeneratePlugin(name = "qhorus.suggest-template",
                    description = "Suggest which template a message should match — returns matched, near_miss, or new_template",
                    subject = "content")
    @PlatformQuery("Suggest which template content should match — returns matched, near_miss, or new_template")
    public TemplateSuggestion suggestTemplate(String content, Optional<String> messageType) {
        MessageType type = messageType.map(mt -> MessageType.valueOf(mt.toUpperCase())).orElse(null);
        return expansionService.suggestTemplate(content, type);
    }

    @GeneratePlugin(name = "qhorus.validate-candidates",
                    description = "Validate all STAGED candidates for a namespace — collision detection + quality check",
                    subject = "namespace")
    @PlatformQuery("Validate all STAGED candidates for a namespace — collision detection + quality check")
    public ValidationReport validateCandidates(String namespace) {
        List<CorpusCandidate> staged = candidateStore.findByNamespaceAndStatus(
                namespace, CandidateStatus.STAGED);
        List<CandidateValidation> results = validator.validateBatch(staged, registry);
        int pass = (int) results.stream().filter(CandidateValidation::passed).count();
        return new ValidationReport(namespace, results, pass, results.size() - pass, List.of());
    }

    @GeneratePlugin(name = "qhorus.stage-candidate",
                    description = "Stage a candidate pattern for review",
                    subject = "pattern")
    @PlatformMutation("Stage a candidate pattern for review. candidateType: PATTERN, TEMPLATE, NAMESPACE")
    public CorpusCandidate stageCandidate(String namespace, String templateName, String pattern,
                                           String candidateType, Optional<String> variables,
                                           Optional<String> applicableTypes,
                                           Optional<Long> sourceMessageId) {
        CandidateType type = CandidateType.valueOf(candidateType.toUpperCase());
        List<MessageType> types = applicableTypes
                .filter(s -> !s.isBlank())
                .map(s -> MessageType.parseTypes(s).stream().toList())
                .orElse(List.of());
        return expansionService.stageCandidate(namespace, templateName, pattern, type,
                variables.orElse(null), types, sourceMessageId.orElse(null),
                currentPrincipal.actorId(), currentPrincipal.tenancyId());
    }

    @GeneratePlugin(name = "qhorus.list-candidates",
                    description = "List candidates filtered by status and/or namespace")
    @PlatformQuery("List candidates filtered by status and/or namespace")
    public List<CorpusCandidate> listCandidates(Optional<String> status, Optional<String> namespace) {
        if (namespace.isPresent() && status.isPresent()) {
            return candidateStore.findByNamespaceAndStatus(namespace.get(),
                    CandidateStatus.valueOf(status.get().toUpperCase()));
        }
        if (namespace.isPresent()) return candidateStore.findByNamespace(namespace.get());
        if (status.isPresent()) return candidateStore.findByStatus(
                CandidateStatus.valueOf(status.get().toUpperCase()));
        return candidateStore.findByStatus(CandidateStatus.STAGED);
    }

    @GeneratePlugin(name = "qhorus.approve-candidate",
                    description = "Approve a single candidate — validates and hot-loads into registry",
                    subject = "candidateId")
    @PlatformMutation("Approve a single candidate — validates, hot-loads into registry. NAMESPACE requires rationale")
    public CorpusCandidate approveCandidate(UUID candidateId, Optional<String> rationale) {
        return approvalService.approve(candidateId, rationale.orElse(null),
                currentPrincipal.actorId());
    }

    @GeneratePlugin(name = "qhorus.approve-validated",
                    description = "Batch-approve all STAGED candidates that pass validation",
                    subject = "namespace")
    @PlatformMutation("Batch-approve all STAGED candidates for a namespace that pass validation")
    public ApprovalResult approveValidated(String namespace) {
        return approvalService.approveValidated(namespace, currentPrincipal.actorId());
    }

    @GeneratePlugin(name = "qhorus.reject-candidate",
                    description = "Reject a candidate with reason",
                    subject = "candidateId")
    @PlatformMutation("Reject a candidate with reason")
    public CorpusCandidate rejectCandidate(UUID candidateId, String reason) {
        return approvalService.reject(candidateId, reason, currentPrincipal.actorId());
    }

    @GeneratePlugin(name = "qhorus.deactivate-candidate",
                    description = "Deactivate a previously approved candidate — removes from live registry",
                    subject = "candidateId")
    @PlatformMutation("Deactivate a previously approved candidate — removes from live registry")
    public CorpusCandidate deactivateCandidate(UUID candidateId) {
        return approvalService.deactivate(candidateId, currentPrincipal.actorId());
    }
}

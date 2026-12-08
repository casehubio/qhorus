package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.TextNormaliser;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.api.governance.TemplateSuggestion;
import io.casehub.qhorus.api.governance.UnmatchedMessage;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.store.CorpusCandidateStore;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

public class CorpusExpansionService {

    private final GovernanceMatchReader matchReader;
    private final CorpusCandidateStore candidateStore;
    private final GovernanceActMatchingService matchingService;
    private final TextNormaliser normaliser;

    public CorpusExpansionService(GovernanceMatchReader matchReader,
                                  CorpusCandidateStore candidateStore,
                                  GovernanceActMatchingService matchingService,
                                  TextNormaliser normaliser) {
        this.matchReader = matchReader;
        this.candidateStore = candidateStore;
        this.matchingService = matchingService;
        this.normaliser = normaliser;
    }

    public List<UnmatchedMessage> listUnmatched(UUID channelId, Long afterEntryId,
                                                 int limit, String tenancyId) {
        List<UnmatchedMessage> raw = matchReader.findUnmatchedMessages(channelId, afterEntryId, limit, tenancyId);
        Map<String, UnmatchedMessage> deduped = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();

        for (UnmatchedMessage msg : raw) {
            String normalised = normaliser.normalise(msg.content()).canonical();
            counts.merge(normalised, 1, Integer::sum);
            deduped.putIfAbsent(normalised, msg);
        }

        List<UnmatchedMessage> results = new ArrayList<>();
        for (var entry : deduped.entrySet()) {
            UnmatchedMessage original = entry.getValue();
            int count = counts.get(entry.getKey());
            results.add(new UnmatchedMessage(original.entryId(), original.content(),
                    original.messageType(), original.channelId(), original.sender(),
                    original.occurredAt(), count));
        }

        results.sort((a, b) -> Integer.compare(b.occurrenceCount(), a.occurrenceCount()));
        return results;
    }

    public TemplateSuggestion suggestTemplate(String content, MessageType messageType) {
        GovernanceActMatch result = matchingService.match(content, messageType);
        return switch (result) {
            case GovernanceActMatch.Matched m ->
                    TemplateSuggestion.matched(m.namespace(), m.templateName(), m.confidence().score());
            case GovernanceActMatch.NearMiss n ->
                    TemplateSuggestion.nearMiss(n.namespace(), n.suggestedTemplate(), n.suggestedFormat());
            case GovernanceActMatch.Unmatched u -> {
                Set<String> namespaces = new TreeSet<>(matchingService.resolveNamespaces(messageType));
                String namespace = namespaces.isEmpty() ? "governance:uncategorised" : namespaces.iterator().next();
                String templateName = deriveTemplateName(content);
                yield TemplateSuggestion.newTemplate(namespace, templateName);
            }
        };
    }

    public CorpusCandidate stageCandidate(String namespace, String templateName, String pattern,
                                           CandidateType candidateType, String variables,
                                           List<MessageType> applicableTypes,
                                           Long sourceMessageId, String createdBy, String tenancyId) {
        return candidateStore.put(new CorpusCandidate(null, namespace, templateName, pattern,
                candidateType, CandidateStatus.STAGED, variables, applicableTypes,
                sourceMessageId, createdBy, null, null, tenancyId, null, null));
    }

    private static String deriveTemplateName(String content) {
        String[] words = content.toLowerCase().replaceAll("[^a-z0-9\\s]", "").trim().split("\\s+");
        if (words.length == 0) return "unknown";
        if (words.length <= 3) return String.join("_", words);
        return words[0] + "_" + words[1] + "_" + words[2];
    }
}

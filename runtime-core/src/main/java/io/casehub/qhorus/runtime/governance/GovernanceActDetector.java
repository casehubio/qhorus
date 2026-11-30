package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.api.spi.SuggestedAction;
import io.casehub.qhorus.api.store.CommitmentReader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class GovernanceActDetector {

    private static final String SOURCE = "governance:detect";
    private static final String IMPLICIT_NAMESPACE = "governance:implicit";

    private final GovernanceActMatchingService matchingService;
    private final CommitmentReader commitmentReader;
    private final ObjectMapper objectMapper;

    public GovernanceActDetector(GovernanceActMatchingService matchingService,
                                  CommitmentReader commitmentReader,
                                  ObjectMapper objectMapper) {
        this.matchingService = matchingService;
        this.commitmentReader = commitmentReader;
        this.objectMapper = objectMapper;
    }

    public List<DispatchAdvisory> detect(String content, MessageType type,
                                          String sender, UUID channelId) {
        if (content == null || content.isBlank()) return List.of();

        GovernanceActMatch result = matchingService.match(content, type);
        List<DispatchAdvisory> advisories = new ArrayList<>(2);

        switch (result) {
            case GovernanceActMatch.Matched m -> {
                advisories.add(matchedAdvisory(m));
                if (IMPLICIT_NAMESPACE.equals(m.namespace())) {
                    checkGap(m, sender, channelId, advisories);
                }
            }
            case GovernanceActMatch.NearMiss n -> advisories.add(nearMissAdvisory(n));
            case GovernanceActMatch.Unmatched u -> {}
        }
        return advisories;
    }

    private DispatchAdvisory matchedAdvisory(GovernanceActMatch.Matched m) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("template_namespace", m.namespace());
        evidence.put("template_name", m.templateName());
        try {
            evidence.put("template_fields", objectMapper.writeValueAsString(m.fields()));
        } catch (JsonProcessingException e) {
            evidence.put("template_fields", m.fields().toString());
        }
        evidence.put("template_score", m.score());
        return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                "Governance act detected: " + m.namespace() + ":" + m.templateName(),
                evidence, SuggestedAction.LOG);
    }

    private DispatchAdvisory nearMissAdvisory(GovernanceActMatch.NearMiss n) {
        return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                "Near-miss: message resembles template '" + n.suggestedTemplate()
                        + "' — try: " + n.suggestedFormat(),
                Map.of("suggestedTemplate", n.suggestedTemplate(),
                       "suggestedFormat", n.suggestedFormat()),
                SuggestedAction.LOG);
    }

    private void checkGap(GovernanceActMatch.Matched m, String sender,
                           UUID channelId, List<DispatchAdvisory> advisories) {
        var openCommitments = commitmentReader.findOpenByObligor(sender, channelId);
        if (openCommitments.isEmpty()) {
            advisories.add(new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                    "Implicit governance act without commitment record: "
                            + m.templateName() + " by " + sender,
                    Map.of("gap", "implicit_commitment_without_record",
                           "detectedTemplate", m.templateName(),
                           "sender", sender,
                           "channelId", channelId.toString()),
                    SuggestedAction.INVESTIGATE));
        }
    }
}

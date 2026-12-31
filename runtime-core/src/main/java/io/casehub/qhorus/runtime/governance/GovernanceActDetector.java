package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.platform.api.nlp.ConfidenceScore;
import io.casehub.platform.api.nlp.ResolvedStep;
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
    private static final String STRUCTURED_SOURCE = "governance:structured";
    private static final String MISMATCH_SOURCE   = "governance:mismatch";
    private static final String CORPUS_SOURCE     = "governance:corpus";
    private static final String INTENT_CORPUS_MISMATCH_SOURCE = "governance:intent-corpus-mismatch";

    private static final String UNMATCHED_NAMESPACE = "governance:unmatched";


    private static final String IMPLICIT_NAMESPACE = "governance:implicit";

    private final GovernanceActMatchingService matchingService;
    private final CommitmentReader commitmentReader;
    private final ObjectMapper objectMapper;
    private final IntentNormaliserExtractionLayer intentLayer;
    private final GovernanceFeedbackAdapter       feedbackAdapter;
    private final GovernanceSessionReporter       sessionReporter;


    public GovernanceActDetector(GovernanceActMatchingService matchingService,
                                  CommitmentReader commitmentReader,
                                  ObjectMapper objectMapper) {
        this(matchingService, commitmentReader, objectMapper, null);
    }

    public GovernanceActDetector(GovernanceActMatchingService matchingService,
                                 CommitmentReader commitmentReader,
                                 ObjectMapper objectMapper,
                                 IntentNormaliserExtractionLayer intentLayer) {
        this(matchingService, commitmentReader, objectMapper, intentLayer, null);
    }

    public GovernanceActDetector(GovernanceActMatchingService matchingService,
                                 CommitmentReader commitmentReader,
                                 ObjectMapper objectMapper,
                                 IntentNormaliserExtractionLayer intentLayer,
                                 GovernanceFeedbackAdapter feedbackAdapter) {
        this(matchingService, commitmentReader, objectMapper, intentLayer, feedbackAdapter, null);
    }

    public GovernanceActDetector(GovernanceActMatchingService matchingService,
                                 CommitmentReader commitmentReader,
                                 ObjectMapper objectMapper,
                                 IntentNormaliserExtractionLayer intentLayer,
                                 GovernanceFeedbackAdapter feedbackAdapter,
                                 GovernanceSessionReporter sessionReporter) {
        this.matchingService  = matchingService;
        this.commitmentReader = commitmentReader;
        this.objectMapper     = objectMapper;
        this.intentLayer      = intentLayer;
        this.feedbackAdapter  = feedbackAdapter;
        this.sessionReporter  = sessionReporter;
    }


    public List<DispatchAdvisory> detect(String content, MessageType type,
                                         String sender, UUID channelId) {
        return detect(content, type, sender, channelId, null, java.util.Set.of());
    }

    public List<DispatchAdvisory> detect(String content, MessageType type,
                                         String sender, UUID channelId,
                                         io.casehub.qhorus.api.governance.StructuredDeclaration structured,
                                         java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> enabledLayers) {
        List<DispatchAdvisory> advisories = new ArrayList<>(4);

        DispatchAdvisory structuredAdvisory = null;
        if (structured != null && enabledLayers.contains(io.casehub.qhorus.api.governance.GovernanceExtractionLayer.MCP_STRUCTURED)) {
            structuredAdvisory = structuredAdvisory(structured);
            advisories.add(structuredAdvisory);
        }

        GovernanceActMatch.Matched corpusMatch = null;
        if (content != null && !content.isBlank()) {
            GovernanceActMatch result = matchingService.match(content, type);
            switch (result) {
                case GovernanceActMatch.Matched m -> {
                    corpusMatch = m;
                    if (enabledLayers.contains(io.casehub.qhorus.api.governance.GovernanceExtractionLayer.CORPUS_MATCH)) {
                        advisories.add(corpusAdvisory(m));
                    } else {
                        advisories.add(matchedAdvisory(m));
                    }
                    if (IMPLICIT_NAMESPACE.equals(m.namespace())) {
                        checkGap(m, sender, channelId, advisories);
                    }
                    if (structuredAdvisory != null) {
                        checkMismatch(structured, m, advisories);
                    }
                }
                case GovernanceActMatch.NearMiss n -> advisories.add(nearMissAdvisory(n));
                case GovernanceActMatch.Unmatched u -> advisories.add(unmatchedAdvisory(content));
            }
        }

        boolean intentResolvedSameAct = false;
        if (intentLayer != null && content != null && !content.isBlank()
            && enabledLayers.contains(io.casehub.qhorus.api.governance.GovernanceExtractionLayer.NLP_AUDIT)) {
            List<DispatchAdvisory> intentAdvisories = intentLayer.extract(content, type, sender, channelId);
            advisories.addAll(intentAdvisories);
            if (corpusMatch != null) {
                checkIntentCorpusMismatch(corpusMatch, intentAdvisories, advisories);
                intentResolvedSameAct = intentResolvedSameAct(corpusMatch, intentAdvisories);
            }
        }

        if (feedbackAdapter != null && feedbackAdapter.isAvailable() && content != null && !content.isBlank()) {
            if (corpusMatch != null && !intentResolvedSameAct) {
                feedbackAdapter.confirmAct(corpusMatch.templateName(), corpusMatch.namespace(),
                                           content, corpusMatch.fields());
            } else if (structured != null && structuredAdvisory != null) {
                feedbackAdapter.confirmAct(structured.templateName(), structured.namespace(),
                                           content, structured.fields());
            }
        }

        reportMultiActSession(advisories, content);

        return advisories;
    }

    private void reportMultiActSession(List<DispatchAdvisory> advisories, String content) {
        if (sessionReporter == null || !sessionReporter.isAvailable() || content == null) {
            return;
        }
        LinkedHashMap<String, ResolvedStep> deduped = new LinkedHashMap<>();
        for (DispatchAdvisory a : advisories) {
            Object name = a.evidence().get("template_name");
            Object ns   = a.evidence().get("template_namespace");
            if (name == null || ns == null || "unmatched".equals(name)) {
                continue;
            }
            String key = ns + ":" + name;
            if (!deduped.containsKey(key)) {
                var intent = new io.casehub.platform.api.nlp.AtomicIntent(
                        name.toString(), ns.toString(), java.util.Set.of());
                deduped.put(key, new ResolvedStep(intent, content, Map.of()));
            }
        }
        if (deduped.size() >= 2) {
            sessionReporter.reportIfMultiAct("governance", content, List.copyOf(deduped.values()));
        }
    }


    private DispatchAdvisory structuredAdvisory(io.casehub.qhorus.api.governance.StructuredDeclaration decl) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        if (decl.namespace() != null) {
            evidence.put("template_namespace", decl.namespace());
        }
        evidence.put("template_name", decl.templateName());
        try {
            evidence.put("template_fields", objectMapper.writeValueAsString(decl.fields()));
        } catch (JsonProcessingException e) {
            evidence.put("template_fields", decl.fields().toString());
        }
        evidence.put("template_score", 1.0);
        return new DispatchAdvisory(STRUCTURED_SOURCE, Severity.ADVISORY,
                                    "Structured governance declaration: "
                                    + (decl.namespace() != null ? decl.namespace() + ":" : "")
                                    + decl.templateName(),
                                    evidence, SuggestedAction.LOG);
    }

    private DispatchAdvisory corpusAdvisory(GovernanceActMatch.Matched m) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("template_namespace", m.namespace());
        evidence.put("template_name", m.templateName());
        try {
            evidence.put("template_fields", objectMapper.writeValueAsString(m.fields()));
        } catch (JsonProcessingException e) {
            evidence.put("template_fields", m.fields().toString());
        }
        evidence.put("template_score", m.confidence().score());
        evidence.put("confidence_band", m.confidence().band().name());
        return new DispatchAdvisory(CORPUS_SOURCE, Severity.ADVISORY,
                                    "Corpus-matched governance act: " + m.namespace() + ":" + m.templateName(),
                                    evidence, SuggestedAction.LOG);
    }


    private void checkMismatch(io.casehub.qhorus.api.governance.StructuredDeclaration structured,
                               GovernanceActMatch.Matched nlpMatch,
                               List<DispatchAdvisory> advisories) {
        boolean nameMatches = structured.templateName().equals(nlpMatch.templateName());
        boolean nsMatches = structured.namespace() == null
                            || structured.namespace().equals(nlpMatch.namespace());
        if (!nameMatches || !nsMatches) {
            String nlpQualified = nlpMatch.namespace() + ":" + nlpMatch.templateName();
            String structuredQualified = (structured.namespace() != null
                                          ? structured.namespace() + ":" : "") + structured.templateName();
            advisories.add(new DispatchAdvisory(MISMATCH_SOURCE, Severity.WARNING,
                                                "Governance mismatch: structured declares '" + structuredQualified
                                                + "' but NLP detected '" + nlpQualified + "'",
                                                Map.of("structured_template", structuredQualified,
                                                       "nlp_template", nlpQualified,
                                                       "nlp_score", nlpMatch.confidence().score()),
                                                SuggestedAction.INVESTIGATE));
        }
    }

    private void checkIntentCorpusMismatch(GovernanceActMatch.Matched corpusMatch,
                                           List<DispatchAdvisory> intentAdvisories,
                                           List<DispatchAdvisory> advisories) {
        for (DispatchAdvisory intentAdvisory : intentAdvisories) {
            Object intentName = intentAdvisory.evidence().get("template_name");
            Object intentNs   = intentAdvisory.evidence().get("template_namespace");
            if (intentName == null || intentNs == null) {
                continue;
            }
            boolean nameMatches = corpusMatch.templateName().equals(intentName);
            boolean nsMatches   = corpusMatch.namespace().equals(intentNs);
            if (!nameMatches || !nsMatches) {
                String corpusQualified = corpusMatch.namespace() + ":" + corpusMatch.templateName();
                String intentQualified = intentNs + ":" + intentName;
                advisories.add(new DispatchAdvisory(INTENT_CORPUS_MISMATCH_SOURCE, Severity.WARNING,
                                                    "Intent-corpus mismatch: corpus detected '" + corpusQualified
                                                    + "' but intent-normaliser resolved '" + intentQualified + "'",
                                                    Map.of("corpus_template", corpusQualified,
                                                           "intent_template", intentQualified,
                                                           "corpus_score", corpusMatch.confidence().score(),
                                                           "intent_score", intentAdvisory.evidence().getOrDefault("template_score", 0.0)),
                                                    SuggestedAction.INVESTIGATE));
                return;
            }
        }
    }

    private static boolean intentResolvedSameAct(GovernanceActMatch.Matched corpusMatch,
                                                 List<DispatchAdvisory> intentAdvisories) {
        for (DispatchAdvisory a : intentAdvisories) {
            if (corpusMatch.templateName().equals(a.evidence().get("template_name"))
                && corpusMatch.namespace().equals(a.evidence().get("template_namespace"))) {
                return true;
            }
        }
        return false;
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
        evidence.put("template_score", m.confidence().score());
        evidence.put("confidence_band", m.confidence().band().name());
        Severity severity = severityForBand(m.confidence());
        SuggestedAction action = m.confidence().band() == ConfidenceScore.ConfidenceBand.ESCALATE
                ? SuggestedAction.INVESTIGATE : SuggestedAction.LOG;
        return new DispatchAdvisory(SOURCE, severity,
                "Governance act detected: " + m.namespace() + ":" + m.templateName(),
                evidence, action);
    }

    private static Severity severityForBand(ConfidenceScore confidence) {
        return switch (confidence.band()) {
            case AUTO_EXECUTE -> Severity.ADVISORY;
            case CONFIRM -> Severity.WARNING;
            case ESCALATE -> Severity.WARNING;
        };
    }

    private DispatchAdvisory nearMissAdvisory(GovernanceActMatch.NearMiss n) {
        return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                "Near-miss: message resembles template '" + n.suggestedTemplate()
                        + "' — try: " + n.suggestedFormat(),
                Map.of("suggestedTemplate", n.suggestedTemplate(),
                       "suggestedFormat", n.suggestedFormat()),
                SuggestedAction.LOG);
    }

    private DispatchAdvisory unmatchedAdvisory(String content) {
        return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                                    "No governance act template matched",
                                    Map.of("template_namespace", UNMATCHED_NAMESPACE,
                                           "template_name", "unmatched",
                                           "template_score", 0.0),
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

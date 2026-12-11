package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.AtomicIntent;
import io.casehub.platform.api.nlp.ConfidenceScore;
import io.casehub.platform.api.nlp.IntentFeedback;
import io.casehub.platform.api.nlp.IntentRegistry;
import io.casehub.platform.api.nlp.IntentResolution;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class GovernanceFeedbackAdapter {

    private final IntentRegistry intentRegistry;
    private final IntentFeedback feedback;

    public GovernanceFeedbackAdapter(IntentRegistry intentRegistry, IntentFeedback feedback) {
        this.intentRegistry = Objects.requireNonNull(intentRegistry, "intentRegistry");
        this.feedback = Objects.requireNonNull(feedback, "feedback");
    }

    public void confirmAct(String actTypeName, String namespace,
                           String originalText, Map<String, String> extractedFields) {
        AtomicIntent intent = intentRegistry.resolve(actTypeName, namespace)
                .orElseGet(() -> {
                    var newIntent = new AtomicIntent(actTypeName, namespace,
                            extractedFields != null ? extractedFields.keySet() : Set.of());
                    intentRegistry.register(newIntent);
                    return newIntent;
                });

        var resolved = new IntentResolution.Resolved(
                intent,
                ConfidenceScore.of(1.0),
                extractedFields != null ? extractedFields : Map.of());

        feedback.confirm(resolved, originalText);
    }
}

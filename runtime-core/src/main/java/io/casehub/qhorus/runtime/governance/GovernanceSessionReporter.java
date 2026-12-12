package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.CompositionMode;
import io.casehub.platform.api.nlp.IntentResolution;
import io.casehub.platform.api.nlp.IntentSessionReporter;
import io.casehub.platform.api.nlp.ResolvedStep;

import java.util.List;
import java.util.Objects;

public class GovernanceSessionReporter {

    private final IntentSessionReporter sessionReporter;

    public GovernanceSessionReporter(IntentSessionReporter sessionReporter) {
        this.sessionReporter = sessionReporter;
    }

    protected GovernanceSessionReporter() {
        this(null);
    }

    public boolean isAvailable() {
        return sessionReporter != null;
    }

    public void reportIfMultiIntent(String namespace, String originalText,
                                     List<IntentResolution.Resolved> resolvedIntents) {
        if (!isAvailable() || resolvedIntents == null || resolvedIntents.size() < 2) {
            return;
        }

        List<ResolvedStep> steps = resolvedIntents.stream()
                .map(r -> new ResolvedStep(r.intent(), originalText, r.extractedFields()))
                .toList();

        sessionReporter.reportSession(namespace, steps, CompositionMode.UNORDERED);
    }
}

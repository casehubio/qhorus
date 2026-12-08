package io.casehub.qhorus.api.governance;

import io.casehub.platform.api.nlp.ConfidenceScore;

import java.util.Map;
import java.util.Objects;

public sealed interface GovernanceActMatch {

    record Matched(String namespace, String templateName,
                   Map<String, String> fields, ConfidenceScore confidence)
            implements GovernanceActMatch {
        public Matched {
            Objects.requireNonNull(namespace);
            Objects.requireNonNull(templateName);
            Objects.requireNonNull(confidence);
            fields = fields != null ? Map.copyOf(fields) : Map.of();
        }
    }

    record NearMiss(String namespace, String suggestedTemplate,
                    String suggestedFormat) implements GovernanceActMatch {
        public NearMiss {
            Objects.requireNonNull(namespace);
            Objects.requireNonNull(suggestedTemplate);
            Objects.requireNonNull(suggestedFormat);
        }
    }

    record Unmatched() implements GovernanceActMatch {}
}

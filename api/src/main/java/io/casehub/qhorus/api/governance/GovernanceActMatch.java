package io.casehub.qhorus.api.governance;

import java.util.Map;
import java.util.Objects;

public sealed interface GovernanceActMatch {

    record Matched(String namespace, String templateName,
                   Map<String, String> fields, double score)
            implements GovernanceActMatch {
        public Matched {
            Objects.requireNonNull(namespace);
            Objects.requireNonNull(templateName);
            fields = fields != null ? Map.copyOf(fields) : Map.of();
            if (score <= 0.0 || score > 1.0) {
                throw new IllegalArgumentException("Score must be in (0, 1.0]: " + score);
            }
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

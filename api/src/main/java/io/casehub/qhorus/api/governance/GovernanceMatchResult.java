package io.casehub.qhorus.api.governance;

import java.util.Map;

public record GovernanceMatchResult(
        String outcome,
        String namespace,
        String templateName,
        Map<String, String> fields,
        Double score,
        String suggestedFormat) {

    public static GovernanceMatchResult matched(String namespace, String templateName,
                                                 Map<String, String> fields, double score) {
        return new GovernanceMatchResult("matched", namespace, templateName, fields, score, null);
    }

    public static GovernanceMatchResult nearMiss(String namespace, String suggestedTemplate,
                                                  String suggestedFormat) {
        return new GovernanceMatchResult("near_miss", namespace, suggestedTemplate, null, null, suggestedFormat);
    }

    public static GovernanceMatchResult unmatched() {
        return new GovernanceMatchResult("unmatched", null, null, null, null, null);
    }
}

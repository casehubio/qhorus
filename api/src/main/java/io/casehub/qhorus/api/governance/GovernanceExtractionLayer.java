package io.casehub.qhorus.api.governance;

import java.util.EnumSet;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public enum GovernanceExtractionLayer {
    MCP_STRUCTURED,
    NLP_AUDIT,
    CORPUS_MATCH;

    private static final Logger LOG = Logger.getLogger(GovernanceExtractionLayer.class.getName());

    public static Set<GovernanceExtractionLayer> fromCsv(String csv) {
        if (csv == null || csv.isBlank()) {return Set.of();}
        Set<GovernanceExtractionLayer> result = EnumSet.noneOf(GovernanceExtractionLayer.class);
        for (String token : csv.split(",")) {
            String trimmed = token.strip();
            if (trimmed.isEmpty()) {continue;}
            try {
                result.add(GovernanceExtractionLayer.valueOf(trimmed));
            } catch (IllegalArgumentException e) {
                LOG.warning("Unknown governance extraction layer: " + trimmed);
            }
        }
        return Set.copyOf(result);
    }

    public static String toCsv(Set<GovernanceExtractionLayer> layers) {
        if (layers == null || layers.isEmpty()) {return "";}
        return layers.stream()
                     .sorted()
                     .map(Enum::name)
                     .collect(Collectors.joining(","));
    }
}

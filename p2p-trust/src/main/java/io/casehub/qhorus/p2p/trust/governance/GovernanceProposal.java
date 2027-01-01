package io.casehub.qhorus.p2p.trust.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

public record GovernanceProposal(
        String proposalId,
        GovernanceDecisionType decisionType,
        JsonNode action,
        double quorumThreshold,
        long voteDurationMs,
        long expiryTimestamp,
        String rationale,
        String proposerDid
) {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    public GovernanceProposal withProposerDid(String did) {
        return new GovernanceProposal(proposalId, decisionType, action, quorumThreshold,
                                      voteDurationMs, expiryTimestamp, rationale, did);
    }

    public static GovernanceProposal fromJson(String json) {
        try {
            JsonNode node     = MAPPER.readTree(json);
            JsonNode idNode   = node.get("proposalId");
            JsonNode typeNode = node.get("decisionType");
            if (idNode == null || typeNode == null) {return null;}

            String id = idNode.asText();
            if (id.isEmpty()) {return null;}

            GovernanceDecisionType type;
            try {
                type = GovernanceDecisionType.valueOf(typeNode.asText());
            } catch (IllegalArgumentException e) {
                return null;
            }

            JsonNode action       = node.get("action");
            double   quorum       = node.has("quorumThreshold") ? node.get("quorumThreshold").asDouble() : 0.5;
            long     voteDuration = node.has("voteDurationMs") ? node.get("voteDurationMs").asLong() : 86400000L;
            long     expiry       = node.has("expiryTimestamp") ? node.get("expiryTimestamp").asLong() : 0L;
            String   rationale    = node.has("rationale") ? node.get("rationale").asText() : "";

            return new GovernanceProposal(id, type, action, quorum, voteDuration, expiry, rationale, null);
        } catch (Exception e) {
            return null;
        }
    }
}

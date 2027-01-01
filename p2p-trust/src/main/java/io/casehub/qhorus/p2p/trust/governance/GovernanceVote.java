package io.casehub.qhorus.p2p.trust.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

public record GovernanceVote(String proposalId, VoteValue vote) {

    public enum VoteValue { FOR, AGAINST, ABSTAIN }

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    public static GovernanceVote fromJson(String json) {
        try {
            JsonNode node = MAPPER.readTree(json);
            JsonNode idNode = node.get("proposalId");
            JsonNode voteNode = node.get("vote");
            if (idNode == null || voteNode == null) return null;

            String id = idNode.asText();
            if (id.isEmpty()) return null;

            VoteValue vote;
            try {
                vote = VoteValue.valueOf(voteNode.asText());
            } catch (IllegalArgumentException e) {
                return null;
            }

            return new GovernanceVote(id, vote);
        } catch (Exception e) {
            return null;
        }
    }
}

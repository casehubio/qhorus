package io.casehub.qhorus.p2p.standalone.projection;

import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class EnhancedCommitmentProjection implements EventLogProjection<Map<String, Commitment>> {

    private final UUID channelId;

    public EnhancedCommitmentProjection(String channelName) {
        this.channelId = UUID.nameUUIDFromBytes(channelName.getBytes());
    }

    @Override
    public Map<String, Commitment> identity() {
        return Map.of();
    }

    @Override
    public Map<String, Commitment> apply(Map<String, Commitment> state, EventLogEntry entry) {
        if (entry.domain() != EventDomain.COMMITMENT) {
            return state;
        }
        if (!"STATE_CHANGE".equals(entry.eventType())) {
            return state;
        }

        String[] parts = entry.payload().split("\\|");
        if (parts.length < 2) {
            return state;
        }

        String commitmentId = parts[0];
        CommitmentState newState;
        try {
            newState = CommitmentState.valueOf(parts[1]);
        } catch (IllegalArgumentException e) {
            return state;
        }
        String obligorDid = parts.length >= 3 ? parts[2] : null;

        var result = new HashMap<>(state);
        Commitment existing = result.get(commitmentId);

        if (existing == null) {
            result.put(commitmentId, Commitment.builder()
                    .id(UUID.nameUUIDFromBytes(commitmentId.getBytes()))
                    .correlationId(commitmentId)
                    .channelId(channelId)
                    .messageType(MessageType.COMMAND)
                    .requester(entry.agentDid())
                    .obligor(obligorDid)
                    .state(newState)
                    .createdAt(Instant.ofEpochMilli(entry.timestamp().physicalMs()))
                    .build());
        } else {
            Commitment.Builder builder = existing.toBuilder().state(newState);
            if (obligorDid != null && existing.obligor() == null) {
                builder.obligor(obligorDid);
            }
            if (newState == CommitmentState.ACKNOWLEDGED) {
                builder.acknowledgedAt(Instant.ofEpochMilli(entry.timestamp().physicalMs()));
                if (obligorDid != null) {
                    builder.obligor(obligorDid);
                }
            }
            if (newState.isTerminal()) {
                builder.resolvedAt(Instant.ofEpochMilli(entry.timestamp().physicalMs()));
            }
            result.put(commitmentId, builder.build());
        }

        return Map.copyOf(result);
    }
}

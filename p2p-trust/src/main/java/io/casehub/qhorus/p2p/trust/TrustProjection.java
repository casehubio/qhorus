package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;

public class TrustProjection implements EventLogProjection<TrustState> {

    @Override
    public TrustState identity() {
        return new TrustState();
    }

    @Override
    public TrustState apply(TrustState state, EventLogEntry entry) {
        if (entry.domain() == EventDomain.COMMITMENT) {
            applyCommitmentEvent(state, entry);
        } else if (entry.domain() == EventDomain.METADATA) {
            applyMetadataEvent(state, entry);
        }
        return state;
    }

    private void applyCommitmentEvent(TrustState state, EventLogEntry entry) {
        String did = entry.agentDid();
        var record = state.forDid(did);
        switch (entry.eventType()) {
            case "FULFILLED" -> {
                record.reputation(TrustDimension.COMPETENCE).recordPositive(1.0);
                record.reputation(TrustDimension.RELIABILITY).recordPositive(1.0);
            }
            case "FAILED" -> {
                record.reputation(TrustDimension.COMPETENCE).recordNegative(1.0);
            }
            case "EXPIRED" -> {
                record.reputation(TrustDimension.RELIABILITY).recordNegative(1.0);
            }
            case "DELEGATED" -> {
                record.reputation(TrustDimension.INTEGRITY).recordNegative(0.5);
            }
        }
    }

    private void applyMetadataEvent(TrustState state, EventLogEntry entry) {
        switch (entry.eventType()) {
            case "ATTEST" -> applyAttest(state, entry);
            case "VOUCH" -> applyVouch(state, entry);
        }
    }

    private void applyAttest(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 3) return;
        String targetDid = parts[0];
        String quality = parts[2];
        var record = state.forDid(targetDid);
        if ("positive".equals(quality)) {
            record.reputation(TrustDimension.COMPETENCE).recordPositive(0.5);
        } else if ("negative".equals(quality)) {
            record.reputation(TrustDimension.COMPETENCE).recordNegative(0.5);
        }
    }

    private void applyVouch(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 3) return;
        String voucheeDid = parts[0];
        try {
            double confidence = Double.parseDouble(parts[2]);
            double seed = confidence * 0.3;
            var voucheeRecord = state.forDid(voucheeDid);
            for (var dim : TrustDimension.values()) {
                voucheeRecord.reputation(dim).recordPositive(seed);
            }
        } catch (NumberFormatException e) {
            // malformed vouch payload — ignore
        }
    }
}

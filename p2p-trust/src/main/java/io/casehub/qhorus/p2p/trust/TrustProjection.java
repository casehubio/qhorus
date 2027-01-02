package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;

public class TrustProjection implements EventLogProjection<TrustState> {
    private final VouchPolicy     vouchPolicy;
    private final TrustTierConfig tierConfig;
    private final DecayConfig     decayConfig;
    private final SybilConfig     sybilConfig;

    public TrustProjection() {
        this(null, null, DecayConfig.disabled(), SybilConfig.disabled());
    }

    public TrustProjection(VouchPolicy vouchPolicy, TrustTierConfig tierConfig) {
        this(vouchPolicy, tierConfig, DecayConfig.disabled(), SybilConfig.disabled());
    }

    public TrustProjection(VouchPolicy vouchPolicy, TrustTierConfig tierConfig, DecayConfig decayConfig) {
        this(vouchPolicy, tierConfig, decayConfig, SybilConfig.disabled());
    }

    public TrustProjection(VouchPolicy vouchPolicy, TrustTierConfig tierConfig,
                           DecayConfig decayConfig, SybilConfig sybilConfig) {
        this.vouchPolicy = vouchPolicy;
        this.tierConfig  = tierConfig;
        this.decayConfig = decayConfig;
        this.sybilConfig = sybilConfig;
    }

    @Override
    public TrustState identity() {
        return new TrustState(decayConfig.lambda());
    }

    @Override
    public TrustState apply(TrustState state, EventLogEntry entry) {
        String did     = entry.agentDid();
        var    record  = state.forDid(did);
        long   entryMs = entry.timestamp().physicalMs();

        int cycles = decayConfig.cyclesBetween(record.lastSeenMs(), entryMs);
        if (cycles > 0) {
            record.applyDecayCycles(cycles);
        }
        record.updateLastSeen(entryMs);

        if (entry.domain() == EventDomain.COMMITMENT) {
            applyCommitmentEvent(state, entry);
        } else if (entry.domain() == EventDomain.METADATA) {
            applyMetadataEvent(state, entry);
        }
        return state;
    }

    private void applyCommitmentEvent(TrustState state, EventLogEntry entry) {
        String did     = entry.agentDid();
        var    record  = state.forDid(did);
        long   entryMs = entry.timestamp().physicalMs();

        String[] parts           = entry.payload().split("\\|");
        String   counterpartyDid = (parts.length >= 3 && !parts[2].isEmpty()) ? parts[2] : null;

        if (counterpartyDid != null) {
            record.addCounterparty(counterpartyDid);
        }

        double diversityFactor = computeDiversityFactor(record, counterpartyDid);
        double rateFactor      = computeRateFactor(record, entryMs);

        boolean negative = false;
        switch (entry.eventType()) {
            case "FULFILLED" -> {
                double w = 1.0 * diversityFactor * rateFactor;
                record.reputation(TrustDimension.COMPETENCE).recordPositive(w);
                record.reputation(TrustDimension.RELIABILITY).recordPositive(w);
                record.reputation(TrustDimension.AVAILABILITY).recordPositive(w);
            }
            case "FAILED" -> {
                double w = 1.0 * diversityFactor * rateFactor;
                record.reputation(TrustDimension.COMPETENCE).recordNegative(w);
                negative = true;
            }
            case "EXPIRED" -> {
                double w = 1.0 * diversityFactor * rateFactor;
                record.reputation(TrustDimension.RELIABILITY).recordNegative(w);
                negative = true;
            }
            case "DELEGATED" -> {
                double w = 0.5 * diversityFactor * rateFactor;
                record.reputation(TrustDimension.INTEGRITY).recordNegative(w);
                negative = true;
            }
        }
        if (negative) {
            applyVoucherPenalties(state, did);
        }
    }

    private double computeDiversityFactor(DidTrustRecord record, String counterpartyDid) {
        if (counterpartyDid == null || sybilConfig.diversityThreshold() == 0.0) {
            return 1.0;
        }
        int unique = record.uniqueCounterpartyCount();
        int total  = record.totalCounterpartyInteractions();
        if (total == 0) {
            return 1.0;
        }
        return Math.min(1.0, (double) unique / (total * sybilConfig.diversityThreshold()));
    }

    private double computeRateFactor(DidTrustRecord record, long entryMs) {
        if (sybilConfig.maxEventsPerWindow() == Integer.MAX_VALUE) {
            return 1.0;
        }
        if (record.windowStartMs() < 0 || entryMs >= record.windowStartMs() + sybilConfig.windowMs()) {
            record.resetWindow(entryMs);
        }
        record.incrementEventsInWindow();
        return record.eventsInWindow() <= sybilConfig.maxEventsPerWindow() ? 1.0 : 0.0;
    }

    private void applyMetadataEvent(TrustState state, EventLogEntry entry) {
        switch (entry.eventType()) {
            case "ATTEST" -> applyAttest(state, entry);
            case "VOUCH" -> applyVouch(state, entry);
            case "CAPABILITY_PROOF" -> applyCapabilityProof(state, entry);
            case "CAPABILITY_CHALLENGE" -> {}
            case "ATTEST_CHALLENGE" -> applyAttestChallenge(state, entry);
            case "EQUIVOCATION_PROOF" -> applyEquivocationProof(state, entry);
            case "PEER_TIMEOUT" -> applyPeerTimeout(state, entry);
            case "PEER_DEPARTURE" -> applyPeerDeparture(state, entry);
            case "CROSS_MESH_VOUCH" -> applyCrossMeshVouch(state, entry);
        }
    }

    private void applyAttest(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 3) {return;}
        String targetDid = parts[0];
        String quality   = parts[2];
        var    record    = state.forDid(targetDid);
        if ("positive".equals(quality)) {
            record.reputation(TrustDimension.COMPETENCE).recordPositive(0.5);
        } else if ("negative".equals(quality)) {
            record.reputation(TrustDimension.COMPETENCE).recordNegative(0.5);
        }
    }

    private void applyCapabilityProof(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 2) {return;}
        String capability = parts[1];
        var    record     = state.forDid(entry.agentDid());
        record.reputation(TrustDimension.COMPETENCE).recordPositive(0.5);
        record.forCapability(capability).recordPositive(1.0);
    }

    private void applyAttestChallenge(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 2) {return;}
        String targetDid  = parts[0];
        String capability = parts[1];
        var    record     = state.forDid(targetDid);
        record.reputation(TrustDimension.COMPETENCE).recordNegative(0.25);
        record.forCapability(capability).recordNegative(0.25);
    }

    private void applyPeerTimeout(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 2 || parts[0].isEmpty()) {return;}
        String targetDid = parts[0];
        state.forDid(targetDid).reputation(TrustDimension.AVAILABILITY).recordNegative(1.0);
    }

    private void applyPeerDeparture(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 2 || parts[0].isEmpty()) {return;}
        String departingDid = parts[0];
        try {
            int    openCommitments = Integer.parseInt(parts[1]);
            double penalty         = 1.0 + openCommitments * 0.5;
            state.forDid(departingDid).reputation(TrustDimension.AVAILABILITY).recordNegative(penalty);
        } catch (NumberFormatException e) {
            // malformed payload — ignore
        }
    }


    private static final com.fasterxml.jackson.databind.json.JsonMapper MAPPER =
            com.fasterxml.jackson.databind.json.JsonMapper.builder().build();

    private void applyEquivocationProof(TrustState state, EventLogEntry entry) {
        try {
            var json    = MAPPER.readTree(entry.payload());
            var didNode = json.get("equivocatingDid");
            if (didNode != null && !didNode.asText().isEmpty()) {
                state.forDid(didNode.asText())
                     .reputation(TrustDimension.INTEGRITY).condemn();
            }
        } catch (Exception e) {
            // malformed proof — ignore
        }
    }

    private void applyVouch(TrustState state, EventLogEntry entry) {
        String[] parts = entry.payload().split("\\|");
        if (parts.length < 3) {return;}
        String voucherDid = entry.agentDid();
        String voucheeDid = parts[0];
        try {
            double confidence    = Double.parseDouble(parts[2]);
            double seed          = confidence * 0.3;
            var    voucheeRecord = state.forDid(voucheeDid);
            for (var dim : TrustDimension.values()) {
                voucheeRecord.reputation(dim).recordPositive(seed);
            }
            state.recordVouch(voucherDid, voucheeDid);
        } catch (NumberFormatException e) {
            // malformed vouch payload — ignore
        }
    }

    private void applyVoucherPenalties(TrustState state, String voucheeDid) {
        if (vouchPolicy == null || tierConfig == null) {return;}
        var    voucheeRecord = state.forDid(voucheeDid);
        double penalty       = vouchPolicy.computeVoucherPenalty(voucheeRecord, tierConfig, tierConfig.t1());
        if (penalty > 0) {
            for (String voucherDid : state.vouchersOf(voucheeDid)) {
                state.forDid(voucherDid).reputation(TrustDimension.INTEGRITY).recordNegative(penalty);
            }
        }
    }

    private void applyCrossMeshVouch(TrustState state, EventLogEntry entry) {
        state.forDid(entry.agentDid())
             .reputation(TrustDimension.INTEGRITY).recordPositive(0.25);
    }

}

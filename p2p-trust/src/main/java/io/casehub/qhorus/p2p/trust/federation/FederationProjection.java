package io.casehub.qhorus.p2p.trust.federation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;
import io.casehub.qhorus.p2p.trust.governance.GovernanceDecisionType;
import io.casehub.qhorus.p2p.trust.governance.GovernanceProposal;

public class FederationProjection implements EventLogProjection<FederationState> {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Override
    public FederationState identity() {
        return new FederationState();
    }

    @Override
    public FederationState apply(FederationState state, EventLogEntry entry) {
        if (entry.domain() != EventDomain.METADATA) return state;
        switch (entry.eventType()) {
            case "GOVERNANCE_PROPOSE" -> applyGovernancePropose(state, entry);
            case "FEDERATION_CREDENTIAL" -> applyFederationCredential(state, entry);
            case "FEDERATION_DECLINED" -> applyFederationDeclined(state, entry);
            case "EMERGENCY_SUSPEND" -> applyEmergencySuspend(state, entry);
            case "SUSPENSION_LIFTED" -> applySuspensionLifted(state, entry);
            case "FEDERATION_REVOKED" -> applyFederationRevoked(state, entry);
        }
        return state;
    }

    private void applyGovernancePropose(FederationState state, EventLogEntry entry) {
        GovernanceProposal proposal = GovernanceProposal.fromJson(entry.payload());
        if (proposal == null || proposal.decisionType() != GovernanceDecisionType.MESH_FEDERATION) return;
        try {
            JsonNode action = proposal.action();
            if (action == null) return;
            String actionType = action.has("action") ? action.get("action").asText() : "federate";
            switch (actionType) {
                case "federate" -> {
                    if (!action.has("meshId") || !action.has("discountFactor")) return;
                    String meshId = action.get("meshId").asText();
                    double discountFactor = action.get("discountFactor").asDouble();
                    state.addFederation(FederationRecord.pending(meshId, discountFactor));
                }
                case "revoke" -> {
                    if (!action.has("federationId")) return;
                    String federationId = action.get("federationId").asText();
                    var record = state.federation(federationId);
                    if (record != null && record.status() == FederationStatus.ACTIVE) {
                        record.transitionTo(FederationStatus.REVOKING);
                        record.zeroDiscountFactor();
                        record.setGracePeriodStart(entry.timestamp().physicalMs());
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private void applyFederationCredential(FederationState state, EventLogEntry entry) {
        try {
            JsonNode node = MAPPER.readTree(entry.payload());
            if (!node.has("meshId")) return;
            String meshId = node.get("meshId").asText();
            var record = state.federation(meshId);
            if (record == null) return;
            if (record.status() == FederationStatus.OFFER_SENT) {
                record.transitionTo(FederationStatus.ACTIVE);
            }
        } catch (Exception ignored) {}
    }

    private void applyFederationDeclined(FederationState state, EventLogEntry entry) {
        try {
            JsonNode node = MAPPER.readTree(entry.payload());
            if (!node.has("meshId")) return;
            String meshId = node.get("meshId").asText();
            var record = state.federation(meshId);
            if (record != null && record.status() == FederationStatus.OFFER_SENT) {
                record.transitionTo(FederationStatus.DECLINED);
            }
        } catch (Exception ignored) {}
    }

    private void applyEmergencySuspend(FederationState state, EventLogEntry entry) {
        try {
            JsonNode node = MAPPER.readTree(entry.payload());
            if (!node.has("federationId")) return;
            String federationId = node.get("federationId").asText();
            var record = state.federation(federationId);
            if (record != null && record.status() == FederationStatus.ACTIVE) {
                record.transitionTo(FederationStatus.EMERGENCY_SUSPENDED);
                record.zeroDiscountFactor();
                record.setSuspension(entry.timestamp().physicalMs(), entry.agentDid());
            }
        } catch (Exception ignored) {}
    }

    private void applySuspensionLifted(FederationState state, EventLogEntry entry) {
        try {
            JsonNode node = MAPPER.readTree(entry.payload());
            if (!node.has("federationId")) return;
            String federationId = node.get("federationId").asText();
            var record = state.federation(federationId);
            if (record != null && record.status() == FederationStatus.EMERGENCY_SUSPENDED) {
                record.transitionTo(FederationStatus.ACTIVE);
            }
        } catch (Exception ignored) {}
    }

    private void applyFederationRevoked(FederationState state, EventLogEntry entry) {
        try {
            JsonNode node = MAPPER.readTree(entry.payload());
            if (!node.has("federationId")) return;
            String federationId = node.get("federationId").asText();
            var record = state.federation(federationId);
            if (record != null && (record.status() == FederationStatus.ACTIVE
                    || record.status() == FederationStatus.EMERGENCY_SUSPENDED)) {
                record.transitionTo(FederationStatus.REVOKING);
                record.zeroDiscountFactor();
                record.setGracePeriodStart(entry.timestamp().physicalMs());
            }
        } catch (Exception ignored) {}
    }
}

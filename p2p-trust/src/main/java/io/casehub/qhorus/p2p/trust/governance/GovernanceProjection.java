package io.casehub.qhorus.p2p.trust.governance;

import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;

public class GovernanceProjection implements EventLogProjection<GovernanceState> {

    private final GovernanceConfig config;

    public GovernanceProjection(GovernanceConfig config) {
        this.config = config;
    }

    @Override
    public GovernanceState identity() {
        return new GovernanceState();
    }

    @Override
    public GovernanceState apply(GovernanceState state, EventLogEntry entry) {
        if (entry.domain() != EventDomain.METADATA) return state;
        switch (entry.eventType()) {
            case "GOVERNANCE_PROPOSE" -> applyProposal(state, entry);
            case "GOVERNANCE_VOTE" -> applyVote(state, entry);
        }
        return state;
    }

    private void applyProposal(GovernanceState state, EventLogEntry entry) {
        GovernanceProposal proposal = GovernanceProposal.fromJson(entry.payload());
        if (proposal != null) {
            state.addProposal(proposal.withProposerDid(entry.agentDid()));
        }
    }

    private void applyVote(GovernanceState state, EventLogEntry entry) {
        GovernanceVote vote = GovernanceVote.fromJson(entry.payload());
        if (vote != null) {
            state.recordVote(vote.proposalId(), entry.agentDid(), vote.vote());
        }
    }
}

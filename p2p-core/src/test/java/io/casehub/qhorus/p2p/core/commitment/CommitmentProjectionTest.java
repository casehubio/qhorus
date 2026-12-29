package io.casehub.qhorus.p2p.core.commitment;

import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.*;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CommitmentProjectionTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private PeerIdentity agentB;
    private EventLog log;
    private CommitmentProjection projection;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        agentB = identityProvider.generate();
        log = new EventLog(identityProvider);
        projection = new CommitmentProjection();
    }

    @Test
    void happy_path_open_acknowledged_fulfilled() {
        appendCommitment(agentA, 1L, "c1", CommitmentState.OPEN);
        appendCommitment(agentB, 2L, "c1", CommitmentState.ACKNOWLEDGED);
        appendCommitment(agentB, 3L, "c1", CommitmentState.FULFILLED);
        var state = log.project(projection);
        assertEquals(CommitmentState.FULFILLED, state.get("c1"));
    }

    @Test
    void concurrent_fulfilled_and_expired_resolves_to_fulfilled() {
        appendCommitment(agentA, 1L, "c1", CommitmentState.OPEN);
        appendCommitment(agentA, 2L, "c1", CommitmentState.FULFILLED);
        appendCommitment(agentB, 1L, "c1", CommitmentState.EXPIRED);
        var state = log.project(projection);
        assertEquals(CommitmentState.FULFILLED, state.get("c1"));
    }

    @Test
    void concurrent_declined_and_expired_resolves_to_declined() {
        appendCommitment(agentA, 1L, "c1", CommitmentState.OPEN);
        appendCommitment(agentB, 1L, "c1", CommitmentState.DECLINED);
        appendCommitment(agentA, 2L, "c1", CommitmentState.EXPIRED);
        var state = log.project(projection);
        assertEquals(CommitmentState.DECLINED, state.get("c1"));
    }

    @Test
    void multiple_expired_entries_are_idempotent() {
        appendCommitment(agentA, 1L, "c1", CommitmentState.OPEN);
        appendCommitment(agentA, 2L, "c1", CommitmentState.EXPIRED);
        appendCommitment(agentB, 1L, "c1", CommitmentState.EXPIRED);
        var state = log.project(projection);
        assertEquals(CommitmentState.EXPIRED, state.get("c1"));
    }

    @Test
    void multiple_commitments_track_independently() {
        appendCommitment(agentA, 1L, "c1", CommitmentState.OPEN);
        appendCommitment(agentA, 2L, "c2", CommitmentState.OPEN);
        appendCommitment(agentB, 1L, "c1", CommitmentState.FULFILLED);
        appendCommitment(agentB, 2L, "c2", CommitmentState.DECLINED);
        var state = log.project(projection);
        assertEquals(CommitmentState.FULFILLED, state.get("c1"));
        assertEquals(CommitmentState.DECLINED, state.get("c2"));
    }

    private void appendCommitment(PeerIdentity agent, long seq, String commitmentId, CommitmentState commitmentState) {
        MerkleHash prevHash = lastHash(agent);
        var entry = EventLogEntry.create(
                prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.COMMITMENT,
                "STATE_CHANGE",
                commitmentId + "|" + commitmentState.name(),
                agent.keyPair().getPrivate()
        );
        log.append(entry);
    }

    private MerkleHash lastHash(PeerIdentity agent) {
        var chain = log.entriesForAgent(agent.did());
        return chain.isEmpty() ? MerkleHash.genesis() : chain.get(chain.size() - 1).hash();
    }
}

package io.casehub.qhorus.p2p.standalone.projection;

import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.*;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EnhancedCommitmentProjectionTest {

    private Ed25519Identity identity;
    private PeerIdentity requester;
    private PeerIdentity obligor;
    private EventLog log;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        requester = identity.generate();
        obligor = identity.generate();
        log = new EventLog(identity);
    }

    @Test
    void open_entry_with_obligorDid_produces_commitment() {
        appendCommitment(requester, 1L, "commit-1|OPEN|" + obligor.did());

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertEquals(1, commitments.size());
        Commitment c = commitments.get("commit-1");
        assertEquals(CommitmentState.OPEN, c.state());
        assertEquals(obligor.did(), c.obligor());
        assertEquals(requester.did(), c.requester());
    }

    @Test
    void acknowledged_transitions_state_and_records_obligor() {
        appendCommitment(requester, 1L, "commit-1|OPEN|" + obligor.did());
        appendCommitment(obligor, 2L, "commit-1|ACKNOWLEDGED|" + obligor.did());

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertEquals(CommitmentState.ACKNOWLEDGED, commitments.get("commit-1").state());
        assertNotNull(commitments.get("commit-1").acknowledgedAt());
    }

    @Test
    void fulfilled_transitions_to_terminal() {
        appendCommitment(requester, 1L, "commit-1|OPEN|" + obligor.did());
        appendCommitment(obligor, 1L, "commit-1|ACKNOWLEDGED|" + obligor.did());
        appendCommitment(obligor, 2L, "commit-1|FULFILLED|" + obligor.did());

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertEquals(CommitmentState.FULFILLED, commitments.get("commit-1").state());
        assertNotNull(commitments.get("commit-1").resolvedAt());
    }

    @Test
    void declined_transitions_to_terminal() {
        appendCommitment(requester, 1L, "commit-1|OPEN|" + obligor.did());
        appendCommitment(obligor, 2L, "commit-1|DECLINED|" + obligor.did());

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertEquals(CommitmentState.DECLINED, commitments.get("commit-1").state());
    }

    @Test
    void old_format_without_obligorDid_is_parsed_without_error() {
        appendCommitment(requester, 1L, "commit-1|OPEN");

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertEquals(CommitmentState.OPEN, commitments.get("commit-1").state());
        assertNull(commitments.get("commit-1").obligor());
    }

    @Test
    void multiple_commitments_tracked_independently() {
        appendCommitment(requester, 1L, "commit-1|OPEN|" + obligor.did());
        appendCommitment(requester, 2L, "commit-2|OPEN|" + obligor.did());
        appendCommitment(obligor, 3L, "commit-1|FULFILLED|" + obligor.did());

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertEquals(CommitmentState.FULFILLED, commitments.get("commit-1").state());
        assertEquals(CommitmentState.OPEN, commitments.get("commit-2").state());
    }

    @Test
    void invalid_state_string_is_handled_gracefully() {
        appendCommitment(requester, 1L, "commit-1|INVALID_STATE");

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertTrue(commitments.isEmpty());
    }

    @Test
    void message_domain_entries_are_ignored() {
        MerkleHash prevHash = MerkleHash.genesis();
        var entry = EventLogEntry.create(prevHash,
                VectorClock.of(Map.of(requester.did(), 1L)),
                requester.did(), HybridLogicalClock.of(1001L, 0),
                EventDomain.MESSAGE, "COMMAND", "payload",
                requester.keyPair().getPrivate());
        log.append(entry);

        Map<String, Commitment> commitments = log.project(new EnhancedCommitmentProjection("ch-1"));
        assertTrue(commitments.isEmpty());
    }

    private void appendCommitment(PeerIdentity agent, long seq, String payload) {
        MerkleHash prevHash = lastHash(agent);
        var entry = EventLogEntry.create(prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(), HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.COMMITMENT, "STATE_CHANGE", payload,
                agent.keyPair().getPrivate());
        log.append(entry);
    }

    private MerkleHash lastHash(PeerIdentity agent) {
        var chain = log.entriesForAgent(agent.did());
        return chain.isEmpty() ? MerkleHash.genesis() : chain.get(chain.size() - 1).hash();
    }
}

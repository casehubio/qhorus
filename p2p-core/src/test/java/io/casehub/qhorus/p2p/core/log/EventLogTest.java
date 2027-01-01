package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class EventLogTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity agentA;
    private PeerIdentity agentB;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        agentA = identityProvider.generate();
        agentB = identityProvider.generate();
    }

    @Test
    void append_creates_valid_hash_chain() {
        var log = new EventLog(identityProvider);
        var entry1 = createEntry(agentA, MerkleHash.genesis(), 1L, "first");
        var entry2 = createEntry(agentA, entry1.hash(), 2L, "second");
        log.append(entry1);
        log.append(entry2);
        assertEquals(2, log.size());
        assertEquals(entry1.hash(), entry2.previousHash());
    }

    @Test
    void append_with_wrong_previous_hash_is_rejected() {
        var log = new EventLog(identityProvider);
        var entry1 = createEntry(agentA, MerkleHash.genesis(), 1L, "first");
        log.append(entry1);
        var wrongPrev = createEntry(agentA, MerkleHash.genesis(), 2L, "second");
        var result = log.append(wrongPrev);
        assertEquals(AppendResult.Status.EQUIVOCATION_DETECTED, result.status());
    }

    @Test
    void entries_from_two_agents_merge_via_vector_clock() {
        var log = new EventLog(identityProvider);
        var entryA = createEntry(agentA, MerkleHash.genesis(), 1L, "from-A");
        var entryB = createEntry(agentB, MerkleHash.genesis(), 2L, "from-B");
        log.append(entryA);
        log.append(entryB);
        var causal = log.causalOrder();
        assertEquals(2, causal.size());
        assertEquals("from-A", causal.get(0).payload());
        assertEquals("from-B", causal.get(1).payload());
    }

    @Test
    void projection_folds_entries_to_derived_state() {
        var log = new EventLog(identityProvider);
        log.append(createEntry(agentA, MerkleHash.genesis(), 1L, "increment"));
        log.append(createEntry(agentB, MerkleHash.genesis(), 2L, "increment"));

        var counter = log.project(new EventLogProjection<Long>() {
            @Override
            public Long identity() { return 0L; }

            @Override
            public Long apply(Long state, EventLogEntry entry) {
                return "increment".equals(entry.payload()) ? state + 1 : state;
            }
        });
        assertEquals(2L, counter);
    }

    @Test
    void unsigned_entry_is_rejected() {
        var log = new EventLog(identityProvider);
        var entry = new EventLogEntry(
                MerkleHash.of("fake".getBytes()),
                MerkleHash.genesis(),
                new byte[0],
                VectorClock.of(Map.of(agentA.did(), 1L)),
                agentA.did(),
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                "payload"
        );
        var result = log.append(entry);
        assertEquals(AppendResult.Status.REJECTED, result.status());
    }

    @Test
    void tampered_entry_fails_verification() {
        var log = new EventLog(identityProvider);
        var goodEntry = createEntry(agentA, MerkleHash.genesis(), 1L, "original");
        var tampered = new EventLogEntry(
                goodEntry.hash(),
                goodEntry.previousHash(),
                goodEntry.signature(),
                goodEntry.vectorClock(),
                goodEntry.agentDid(),
                goodEntry.timestamp(),
                goodEntry.domain(),
                goodEntry.eventType(),
                "tampered-payload"
        );
        var result = log.append(tampered);
        assertEquals(AppendResult.Status.REJECTED, result.status());
    }

    @Test
    void causal_order_respects_vector_clocks() {
        var log = new EventLog(identityProvider);
        var late = createEntryWithClock(agentA, MerkleHash.genesis(),
                VectorClock.of(Map.of(agentA.did(), 2L)), 2L, "late");
        var early = createEntryWithClock(agentB, MerkleHash.genesis(),
                VectorClock.of(Map.of(agentB.did(), 1L)), 1L, "early");
        log.append(late);
        log.append(early);
        var ordered = log.causalOrder();
        assertEquals("early", ordered.get(0).payload());
        assertEquals("late", ordered.get(1).payload());
    }

    @Test
    void forked_entry_returns_equivocation_detected() {
        var log = new EventLog(identityProvider);
        var entry1 = createEntry(agentA, MerkleHash.genesis(), 1L, "original");
        log.append(entry1);

        var forked = createEntry(agentA, MerkleHash.genesis(), 1L, "forked-payload");
        AppendResult result = log.append(forked);

        assertEquals(AppendResult.Status.EQUIVOCATION_DETECTED, result.status());
        assertNotNull(result.equivocationProof());
        assertEquals(agentA.did(), result.equivocationProof().equivocatingDid());
        assertEquals(MerkleHash.genesis(), result.equivocationProof().forkPoint());
        assertTrue(result.equivocationProof().verify(identityProvider));
    }

    @Test
    void equivocation_listener_is_notified_on_fork() {
        var log = new EventLog(identityProvider);
        var proofs = new java.util.ArrayList<EquivocationProof>();
        log.addEquivocationListener(proofs::add);

        var entry1 = createEntry(agentA, MerkleHash.genesis(), 1L, "original");
        log.append(entry1);
        var forked = createEntry(agentA, MerkleHash.genesis(), 1L, "forked");
        log.append(forked);

        assertEquals(1, proofs.size());
        assertEquals(agentA.did(), proofs.get(0).equivocatingDid());
    }

    @Test
    void accepted_entry_returns_accepted_status() {
        var log = new EventLog(identityProvider);
        var entry = createEntry(agentA, MerkleHash.genesis(), 1L, "test");
        AppendResult result = log.append(entry);
        assertEquals(AppendResult.Status.ACCEPTED, result.status());
    }

    private EventLogEntry createEntry(PeerIdentity agent, MerkleHash prevHash, long seq, String payload) {
        return EventLogEntry.create(
                prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                payload,
                agent.keyPair().getPrivate()
        );
    }

    private EventLogEntry createEntryWithClock(PeerIdentity agent, MerkleHash prevHash,
                                               VectorClock clock, long seq, String payload) {
        return EventLogEntry.create(
                prevHash,
                clock,
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE,
                "COMMAND",
                payload,
                agent.keyPair().getPrivate()
        );
    }
}

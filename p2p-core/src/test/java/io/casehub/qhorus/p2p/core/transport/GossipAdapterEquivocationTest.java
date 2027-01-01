package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.AppendResult;
import io.casehub.qhorus.p2p.core.log.EquivocationProof;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GossipAdapterEquivocationTest {

    @Test
    void equivocation_proof_propagated_when_fork_detected() {
        var identity = new Ed25519Identity();
        var agent = identity.generate();
        var log = new EventLog(identity);
        var proofs = new ArrayList<EquivocationProof>();

        var adapter = new GossipAdapter(Map.of("ch1", log), null, identity);
        adapter.setEquivocationHandler(proofs::add);

        var entry1 = createEntry(agent, MerkleHash.genesis(), 1L, "original");
        log.append(entry1);

        var forked = createEntry(agent, MerkleHash.genesis(), 1L, "forked");
        var envelope = new GossipEnvelope("ch1", forked);
        adapter.handleIncoming(
                new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agent.did()));

        assertThat(proofs).hasSize(1);
        assertThat(proofs.get(0).equivocatingDid()).isEqualTo(agent.did());
    }

    @Test
    void accepted_entry_does_not_trigger_equivocation_handler() {
        var identity = new Ed25519Identity();
        var agent = identity.generate();
        var log = new EventLog(identity);
        var proofs = new ArrayList<EquivocationProof>();

        var adapter = new GossipAdapter(Map.of("ch1", log), null, identity);
        adapter.setEquivocationHandler(proofs::add);

        var entry = createEntry(agent, MerkleHash.genesis(), 1L, "normal");
        var envelope = new GossipEnvelope("ch1", entry);
        adapter.handleIncoming(
                new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), agent.did()));

        assertThat(proofs).isEmpty();
        assertThat(log.size()).isEqualTo(1);
    }

    private EventLogEntry createEntry(PeerIdentity agent,
                                       MerkleHash prevHash, long seq, String payload) {
        return EventLogEntry.create(prevHash,
                VectorClock.of(Map.of(agent.did(), seq)),
                agent.did(),
                HybridLogicalClock.of(1000L + seq, 0),
                EventDomain.MESSAGE, "COMMAND", payload,
                agent.keyPair().getPrivate());
    }
}

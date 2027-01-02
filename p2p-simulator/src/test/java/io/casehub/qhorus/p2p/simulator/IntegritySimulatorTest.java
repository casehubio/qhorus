package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.transport.GossipEnvelope;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class IntegritySimulatorTest {

    private SimulatedNetwork network;

    @BeforeEach
    void setUp() {
        network = new SimulatedNetwork();
    }

    @AfterEach
    void tearDown() {
        network.stopAll();
    }

    @Test
    void S1_5_equivocation_detected_across_mesh() {
        network.addPeer("equivocator", TrustTierConfig.defaults(), "agent");
        network.addPeer("bob", TrustTierConfig.defaults(), "reviewer");
        network.addPeer("carol", TrustTierConfig.defaults(), "observer");
        network.addPeer("dave", TrustTierConfig.defaults(), "auditor");
        network.startAll();

        for (String name : new String[]{"equivocator", "bob", "carol", "dave"}) {
            network.peer(name).createChannel("ch", ChannelSemantic.APPEND);
        }

// equivocator sends a legitimate entry (produces COMMAND + COMMITMENT = 2 entries)
        network.peer("equivocator").join("ch")
               .sendCommand("role:reviewer", "legitimate");
        network.deliverAll();

// get the FIRST entry's hash — fork from here so entry2 already follows
        var        equivocatorLog = network.peer("equivocator").channelLogForTest("ch");
        var        entries        = equivocatorLog.causalOrder();
        MerkleHash firstEntryHash = entries.get(0).hash();

// create a forked entry with prevHash = firstEntry.hash
// entry2 already chains from firstEntry, so this is equivocation
        var equivocatorId = network.peer("equivocator").identity();
        EventLogEntry forkedEntry = EventLogEntry.create(
                firstEntryHash,
                VectorClock.of(Map.of(equivocatorId.did(), 99L)),
                equivocatorId.did(),
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.MESSAGE, "COMMAND", "forked-entry",
                equivocatorId.keyPair().getPrivate());

// deliver the forked entry directly to peers
        var envelope = new GossipEnvelope("ch", forkedEntry);
        var msg = new TransportMessage("GOSSIP_ENVELOPE",
                                       envelope.serialize(), equivocatorId.did());

        for (String name : new String[]{"bob", "carol", "dave"}) {
            network.deliverDirect(name, msg);
        }

// P3 + P8: all peers should detect equivocation
        for (String name : new String[]{"bob", "carol", "dave"}) {
            var controlLog = network.peer(name).controlLogForTest();
            boolean hasProof = controlLog.causalOrder().stream()
                                         .anyMatch(e -> "EQUIVOCATION_PROOF".equals(e.eventType()));
            assertThat(hasProof)
                    .as("peer %s should detect equivocation", name)
                    .isTrue();
        }
    }

    @Test
    void S1_9_tampered_entry_rejected_by_all_peers() {
        network.addPeer("alice", "agent");
        network.addPeer("bob", "reviewer");
        network.addPeer("carol", "observer");
        network.startAll();

        for (String name : new String[]{"alice", "bob", "carol"}) {
            network.peer(name).createChannel("ch", ChannelSemantic.APPEND);
        }

        // send a legitimate entry first
        network.peer("alice").join("ch")
                .sendCommand("role:reviewer", "legitimate");
        network.deliverAll();

        int bobEntriesBefore = network.peer("bob")
                .channelLogForTest("ch").size();

        // create a tampered entry — wrong signature (different key, same DID)
        var fakeSigner = new Ed25519Identity().generate();
        var aliceId = network.peer("alice").identity();
        var aliceLog = network.peer("alice").channelLogForTest("ch");
        var aliceEntries = aliceLog.causalOrder();
        MerkleHash prevHash = aliceEntries.get(aliceEntries.size() - 1).hash();

        EventLogEntry tamperedEntry = EventLogEntry.create(
                prevHash,
                VectorClock.of(Map.of(aliceId.did(), 99L)),
                aliceId.did(),
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                EventDomain.MESSAGE, "COMMAND", "tampered",
                fakeSigner.keyPair().getPrivate());

        var envelope = new GossipEnvelope("ch", tamperedEntry);
        var msg = new TransportMessage("GOSSIP_ENVELOPE",
                envelope.serialize(), aliceId.did());

        for (String name : new String[]{"bob", "carol"}) {
            network.deliverDirect(name, msg);
        }

        // P3: tampered entry should be rejected
        assertThat(network.peer("bob").channelLogForTest("ch").size())
                .isEqualTo(bobEntriesBefore);
        assertThat(network.peer("carol").channelLogForTest("ch").size())
                .isEqualTo(bobEntriesBefore);
    }
}

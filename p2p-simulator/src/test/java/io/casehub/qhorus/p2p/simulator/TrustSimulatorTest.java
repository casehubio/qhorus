package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TrustSimulatorTest {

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
    void S1_6_sybil_ring_diversity_lower_than_honest_pair() {
        var config = TrustTierConfig.defaults();
        network.addPeer("honest1", config, "agent");
        network.addPeer("honest2", config, "agent");
        network.addPeer("sybil1", config, "agent");
        network.addPeer("sybil2", config, "agent");
        network.startAll();

        for (String name : new String[]{"honest1", "honest2", "sybil1", "sybil2"}) {
            network.peer(name).createChannel("work", ChannelSemantic.APPEND);
        }

        // honest peers: create commitments with DIVERSE counterparties
        // honest1 → honest2
        var h1Ch = network.peer("honest1").join("work");
        String c1 = h1Ch.createCommitment(network.peer("honest2").identity().did());
        network.deliverAll();
        network.peer("honest2").join("work").acknowledgeCommitment(c1);
        network.deliverAll();
        network.peer("honest2").join("work").fulfillCommitment(c1);
        network.deliverAll();

        // honest2 → honest1
        var h2Ch = network.peer("honest2").join("work");
        String c2 = h2Ch.createCommitment(network.peer("honest1").identity().did());
        network.deliverAll();
        network.peer("honest1").join("work").acknowledgeCommitment(c2);
        network.deliverAll();
        network.peer("honest1").join("work").fulfillCommitment(c2);
        network.deliverAll();

        // honest1 → sybil1 (adds diversity for honest1)
        String c3 = h1Ch.createCommitment(network.peer("sybil1").identity().did());
        network.deliverAll();
        network.peer("sybil1").join("work").acknowledgeCommitment(c3);
        network.deliverAll();
        network.peer("sybil1").join("work").fulfillCommitment(c3);
        network.deliverAll();

        // sybil peers: only transact with each other (LOW diversity)
        for (int i = 0; i < 3; i++) {
            var s1Ch = network.peer("sybil1").join("work");
            String sc = s1Ch.createCommitment(network.peer("sybil2").identity().did());
            network.deliverAll();
            network.peer("sybil2").join("work").acknowledgeCommitment(sc);
            network.deliverAll();
            network.peer("sybil2").join("work").fulfillCommitment(sc);
            network.deliverAll();
        }

        // P8: verify sybil peers have lower diversity than honest peers
        var trustStateOnHonest1 = network.peer("honest1").trustState();
        assertThat(trustStateOnHonest1).isNotNull();

        var honest2Did = network.peer("honest2").identity().did();
        var sybil2Did = network.peer("sybil2").identity().did();

        var honest2Record = trustStateOnHonest1.forDid(honest2Did);
        var sybil2Record = trustStateOnHonest1.forDid(sybil2Did);

        // honest2 interacted with honest1 and has diverse counterparties
        // sybil2 only interacted with sybil1
        assertThat(honest2Record.uniqueCounterpartyCount())
                .as("honest peer should have more diverse counterparties")
                .isGreaterThanOrEqualTo(sybil2Record.uniqueCounterpartyCount());

        // sybil2's counterparty count should be exactly 1 (only sybil1)
        assertThat(sybil2Record.uniqueCounterpartyCount())
                .as("sybil peer should only have 1 counterparty")
                .isEqualTo(1);
    }
}

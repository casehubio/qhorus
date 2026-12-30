package io.casehub.qhorus.p2p.standalone.channel;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.standalone.enforcement.P2PProtocolEnforcer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class P2PChannelCommitmentTest {

    private Ed25519Identity identity;
    private PeerIdentity peer;
    private P2PChannel channel;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        peer = identity.generate();
        var eventLog = new EventLog(identity);
        var metadata = P2PChannelMetadata.simple("test-channel", ChannelSemantic.APPEND);
        var enforcer = new P2PProtocolEnforcer(Map.of());
        channel = new P2PChannel("test-channel", metadata, eventLog, null, peer, enforcer, List::of, null);
    }

    @Test
    void createCommitment_returns_id_and_state_is_open() {
        String commitId = channel.createCommitment("did:key:zObligor");
        assertNotNull(commitId);
        assertEquals(CommitmentState.OPEN, channel.commitmentState(commitId));
    }

    @Test
    void full_commitment_lifecycle_open_ack_fulfilled() {
        String commitId = channel.createCommitment("did:key:zObligor");
        assertEquals(CommitmentState.OPEN, channel.commitmentState(commitId));

        channel.acknowledgeCommitment(commitId);
        assertEquals(CommitmentState.ACKNOWLEDGED, channel.commitmentState(commitId));

        channel.fulfillCommitment(commitId);
        assertEquals(CommitmentState.FULFILLED, channel.commitmentState(commitId));
    }

    @Test
    void decline_commitment_transitions_to_declined() {
        String commitId = channel.createCommitment("did:key:zObligor");
        channel.declineCommitment(commitId);
        assertEquals(CommitmentState.DECLINED, channel.commitmentState(commitId));
    }

    @Test
    void commitmentState_for_unknown_id_returns_null() {
        assertNull(channel.commitmentState("nonexistent"));
    }

    @Test
    void acknowledge_after_fulfilled_throws_terminal_guard() {
        String commitId = channel.createCommitment("did:key:zObligor");
        channel.acknowledgeCommitment(commitId);
        channel.fulfillCommitment(commitId);

        assertThrows(IllegalStateException.class,
                () -> channel.acknowledgeCommitment(commitId));
    }

    @Test
    void fulfill_after_declined_throws_terminal_guard() {
        String commitId = channel.createCommitment("did:key:zObligor");
        channel.declineCommitment(commitId);

        assertThrows(IllegalStateException.class,
                () -> channel.fulfillCommitment(commitId));
    }

    @Test
    void sendCommand_auto_commitment_is_queryable() {
        channel.sendCommand("role:test", "do it");

        var entries = channel.entries();
        var commitmentEntry = entries.stream()
                .filter(e -> e.domain() == io.casehub.qhorus.p2p.core.log.EventDomain.COMMITMENT)
                .findFirst().orElseThrow();
        String commitmentId = commitmentEntry.payload().split("\\|")[0];
        assertEquals(CommitmentState.OPEN, channel.commitmentState(commitmentId));
    }

    @Test
    void multiple_independent_commitments() {
        String id1 = channel.createCommitment("did:key:zPeer1");
        String id2 = channel.createCommitment("did:key:zPeer2");

        channel.fulfillCommitment(id1);
        assertEquals(CommitmentState.FULFILLED, channel.commitmentState(id1));
        assertEquals(CommitmentState.OPEN, channel.commitmentState(id2));
    }
}

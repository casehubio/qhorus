package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannel;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannelMetadata;
import io.casehub.qhorus.p2p.standalone.channel.TrustRejectionException;
import io.casehub.qhorus.p2p.trust.TrustDimension;
import io.casehub.qhorus.p2p.trust.TrustTier;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class QhorusPeerTrustTest {

    private Ed25519Identity identityProvider;
    private QhorusPeer peer;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        peer = QhorusPeer.builder()
                .identity(identityProvider.generate())
                .transport(new StubTransport())
                .discovery(new StubDiscovery())
                .trustConfig(TrustTierConfig.defaults())
                .defaultTrustFloor(TrustTier.T1)
                .build();
        peer.start();
    }

    @AfterEach
    void tearDown() {
        peer.stop();
    }

    @Test
    void peerWithTrustConfigExposesTrustState() {
        assertNotNull(peer.trustState());
        assertTrue(peer.trustState().allRecords().isEmpty());
    }

    @Test
    void peerWithoutTrustConfigHasNullTrustState() {
        var simplePeer = QhorusPeer.builder()
                .identity(identityProvider.generate())
                .transport(new StubTransport())
                .discovery(new StubDiscovery())
                .build();
        assertNull(simplePeer.trustState());
        simplePeer.stop();
    }

    @Test
    void channelWithTrustFloorRejectsUntrustedDid() {
        var metadata = new P2PChannelMetadata("guarded", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of(), TrustTier.T2);
        P2PChannel channel = peer.createChannel("guarded", metadata);

        var untrustedDid = identityProvider.generate().did();

        assertThrows(TrustRejectionException.class,
                () -> channel.sendCommand(untrustedDid, "do work"));
    }

    @Test
    void channelWithDefaultFloorRejectsUntrustedDid() {
        P2PChannel channel = peer.createChannel("default-floor", ChannelSemantic.APPEND);

        var untrustedDid = identityProvider.generate().did();

        assertThrows(TrustRejectionException.class,
                () -> channel.sendCommand(untrustedDid, "do work"));
    }

    @Test
    void channelAllowsRoleTargetsRegardlessOfTrust() {
        var metadata = new P2PChannelMetadata("guarded", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of(), TrustTier.T3);
        P2PChannel channel = peer.createChannel("guarded", metadata);

        assertDoesNotThrow(() -> channel.sendCommand("role:code-review", "review this"));
    }

    @Test
    void channelWithT0FloorAllowsAnyone() {
        var metadata = new P2PChannelMetadata("open", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of(), TrustTier.T0);
        P2PChannel channel = peer.createChannel("open", metadata);

        var unknownDid = identityProvider.generate().did();

        assertDoesNotThrow(() -> channel.sendCommand(unknownDid, "open channel work"));
    }

    @Test
    void trustStateUpdatesAsCommitmentsFlow() {
        var metadata = new P2PChannelMetadata("tracking", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of(), TrustTier.T0);
        P2PChannel channel = peer.createChannel("tracking", metadata);

        String agentDid = peer.identity().did();
        channel.dispatch(EventDomain.COMMITMENT, "FULFILLED", "commit-1|FULFILLED|" + agentDid);

        var trustState = peer.trustState();
        var record = trustState.forDid(agentDid);
        assertTrue(record.trustVector().competence() > 0.5);
        assertTrue(record.trustVector().reliability() > 0.5);
    }

    @Test
    void trustStateReflectsNegativeOutcomes() {
        var metadata = new P2PChannelMetadata("tracking", ChannelSemantic.APPEND,
                List.of(), Set.of(), Set.of(), List.of(), TrustTier.T0);
        P2PChannel channel = peer.createChannel("tracking", metadata);

        String agentDid = peer.identity().did();
        channel.dispatch(EventDomain.COMMITMENT, "FAILED", "commit-1|FAILED|" + agentDid);

        var record = peer.trustState().forDid(agentDid);
        assertTrue(record.trustVector().competence() < 0.5);
    }

    static class StubTransport implements TransportProvider {
        @Override public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {}
        @Override public void send(PeerInfo target, TransportMessage message) {}
        @Override public void broadcast(TransportMessage message) {}
        @Override public void stop() {}
    }

    static class StubDiscovery implements DiscoveryProvider {
        @Override public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft) {}
        @Override public List<PeerInfo> activePeers() { return List.of(); }
        @Override public void stop() {}
    }
}

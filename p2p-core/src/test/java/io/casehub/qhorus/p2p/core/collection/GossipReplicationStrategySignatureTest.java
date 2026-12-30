package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.ChangeType;
import io.casehub.qhorus.p2p.api.collection.CollectionEvent;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PublicKey;
import java.security.Signature;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

class GossipReplicationStrategySignatureTest {

    private Ed25519Identity identityProvider;
    private PeerIdentity sender;
    private GossipReplicationStrategy strategy;

    @BeforeEach
    void setUp() {
        identityProvider = new Ed25519Identity();
        sender = identityProvider.generate();
        TransportProvider transport = new StubTransport();
        strategy = new GossipReplicationStrategy(transport, "did:key:zLocal", identityProvider);
    }

    @Test
    void valid_signature_delivers_change_to_handler() {
        var received = new AtomicReference<CollectionEvent>();
        strategy.onReceived(received::set);
        TransportMessage msg = makeSignedMessage("key1", "value1".getBytes(), sender);
        strategy.handleIncoming(msg);
        assertThat(received.get()).isNotNull();
        assertThat(received.get().key()).isEqualTo("key1");
    }

    @Test
    void invalid_signature_silently_drops_change() {
        var received = new AtomicReference<CollectionEvent>();
        strategy.onReceived(received::set);
        byte[] value = "value1".getBytes();
        byte[] hash = CollectionChange.computeContentHash(value);
        var change = new CollectionChange("coll", "key1", value, ChangeType.PUT,
                HybridLogicalClock.of(1000, 0), sender.did(), hash, new byte[]{1, 2, 3});
        TransportMessage msg = new TransportMessage("COLLECTION_CHANGE",
                new CollectionEnvelope(change).serialize(), sender.did());
        strategy.handleIncoming(msg);
        assertThat(received.get()).isNull();
    }

    @Test
    void unknown_sender_did_silently_drops_change() {
        PeerIdentityProvider restrictedProvider = new PeerIdentityProvider() {
            public PeerIdentity generate() { return identityProvider.generate(); }
            public PeerIdentity fromKeyPair(KeyPair kp) { return identityProvider.fromKeyPair(kp); }
            public PublicKey resolvePublicKey(String did) { return null; }
        };
        var restrictedStrategy = new GossipReplicationStrategy(new StubTransport(), "did:key:zLocal", restrictedProvider);
        var received = new AtomicReference<CollectionEvent>();
        restrictedStrategy.onReceived(received::set);
        TransportMessage msg = makeSignedMessage("key1", "value1".getBytes(), sender);
        restrictedStrategy.handleIncoming(msg);
        assertThat(received.get()).isNull();
    }

    @Test
    void tampered_content_hash_drops_before_signature_check() {
        var received = new AtomicReference<CollectionEvent>();
        strategy.onReceived(received::set);
        byte[] value = "value1".getBytes();
        byte[] wrongHash = new byte[32];
        var unsigned = new CollectionChange("coll", "key1", value, ChangeType.PUT,
                HybridLogicalClock.of(1000, 0), sender.did(), wrongHash, new byte[0]);
        byte[] sig = signBytes(unsigned.signedPayload(), sender);
        var change = new CollectionChange("coll", "key1", value, ChangeType.PUT,
                HybridLogicalClock.of(1000, 0), sender.did(), wrongHash, sig);
        TransportMessage msg = new TransportMessage("COLLECTION_CHANGE",
                new CollectionEnvelope(change).serialize(), sender.did());
        strategy.handleIncoming(msg);
        assertThat(received.get()).isNull();
    }

    @Test
    void empty_signature_drops_change() {
        var received = new AtomicReference<CollectionEvent>();
        strategy.onReceived(received::set);
        byte[] value = "value1".getBytes();
        byte[] hash = CollectionChange.computeContentHash(value);
        var change = new CollectionChange("coll", "key1", value, ChangeType.PUT,
                HybridLogicalClock.of(1000, 0), sender.did(), hash, new byte[0]);
        TransportMessage msg = new TransportMessage("COLLECTION_CHANGE",
                new CollectionEnvelope(change).serialize(), sender.did());
        strategy.handleIncoming(msg);
        assertThat(received.get()).isNull();
    }

    private TransportMessage makeSignedMessage(String key, byte[] value, PeerIdentity peer) {
        byte[] hash = CollectionChange.computeContentHash(value);
        var unsigned = new CollectionChange("coll", key, value, ChangeType.PUT,
                HybridLogicalClock.of(1000, 0), peer.did(), hash, new byte[0]);
        byte[] sig = signBytes(unsigned.signedPayload(), peer);
        var signed = new CollectionChange("coll", key, value, ChangeType.PUT,
                HybridLogicalClock.of(1000, 0), peer.did(), hash, sig);
        return new TransportMessage("COLLECTION_CHANGE",
                new CollectionEnvelope(signed).serialize(), peer.did());
    }

    private byte[] signBytes(byte[] data, PeerIdentity peer) {
        try {
            Signature sig = Signature.getInstance("Ed25519");
            sig.initSign(peer.keyPair().getPrivate());
            sig.update(data);
            return sig.sign();
        } catch (GeneralSecurityException e) {
            throw new RuntimeException(e);
        }
    }

    static class StubTransport implements TransportProvider {
        public void start(PeerInfo p, Consumer<TransportMessage> h) {}
        public void send(PeerInfo t, TransportMessage m) {}
        public void broadcast(TransportMessage m) {}
        public void stop() {}
    }
}

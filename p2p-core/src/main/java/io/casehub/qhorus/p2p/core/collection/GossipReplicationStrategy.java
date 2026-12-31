package io.casehub.qhorus.p2p.core.collection;

import io.casehub.qhorus.p2p.api.collection.CollectionEvent;
import io.casehub.qhorus.p2p.api.collection.ReplicationStrategy;
import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;

import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Logger;

public class GossipReplicationStrategy implements ReplicationStrategy {

    private static final Logger LOG            = Logger.getLogger(GossipReplicationStrategy.class.getName());
    static final         int    DEFAULT_FANOUT = 3;

    private final TransportProvider                                     transport;
    private final String                                                localDid;
    private final PeerIdentityProvider                                  identityProvider;
    private final io.casehub.qhorus.p2p.api.transport.DiscoveryProvider discovery;
    private final int                                                   fanout;
    private final List<Consumer<CollectionEvent>>                       handlers = new CopyOnWriteArrayList<>();

    public GossipReplicationStrategy(TransportProvider transport, String localDid,
                                     PeerIdentityProvider identityProvider) {
        this(transport, localDid, identityProvider, null, DEFAULT_FANOUT);
    }

    public GossipReplicationStrategy(TransportProvider transport, String localDid,
                                     PeerIdentityProvider identityProvider,
                                     io.casehub.qhorus.p2p.api.transport.DiscoveryProvider discovery) {
        this(transport, localDid, identityProvider, discovery, DEFAULT_FANOUT);
    }

    public GossipReplicationStrategy(TransportProvider transport, String localDid,
                                     PeerIdentityProvider identityProvider,
                                     io.casehub.qhorus.p2p.api.transport.DiscoveryProvider discovery,
                                     int fanout) {
        this.transport        = transport;
        this.localDid         = localDid;
        this.identityProvider = identityProvider;
        this.discovery        = discovery;
        this.fanout           = fanout;
    }

    @Override
    public void propagate(CollectionEvent event) {
        var envelope = new CollectionEnvelope((CollectionChange) event);
        var message  = new TransportMessage("COLLECTION_CHANGE", envelope.serialize(), localDid);
        if (discovery == null) {
            transport.broadcast(message);
            return;
        }
        List<PeerInfo> peers = discovery.activePeers();
        if (peers.size() <= fanout) {
            transport.broadcast(message);
        } else {
            var shuffled = new java.util.ArrayList<>(peers);
            java.util.Collections.shuffle(shuffled);
            for (int i = 0; i < fanout; i++) {
                transport.send(shuffled.get(i), message);
            }
        }
    }

    @Override
    public void onReceived(Consumer<CollectionEvent> handler) {
        handlers.add(handler);
    }

    @Override
    public void syncPeer(PeerInfo peer) {
        // Initial sync via ChunkedSyncProtocol<CollectionSnapshotEntry> — wired during QhorusPeer assembly
    }

    public void handleIncoming(TransportMessage message) {
        if (!"COLLECTION_CHANGE".equals(message.type())) {return;}
        try {
            var envelope = CollectionEnvelope.deserialize(message.payload());
            var change   = envelope.change();
            if (!verifyContentHash(change)) {
                LOG.warning("Content hash mismatch — dropping change for " + change.key());
                return;
            }
            if (!verifySignature(change)) {
                LOG.warning("Signature verification failed — dropping change from " + change.agentDid());
                return;
            }
            handlers.forEach(h -> h.accept(change));
        } catch (Exception e) {
            LOG.warning("Invalid CollectionEnvelope — dropped");
        }
    }

    private boolean verifyContentHash(CollectionChange change) {
        try {
            byte[] computed = MessageDigest.getInstance("SHA-256").digest(change.value());
            return Arrays.equals(computed, change.contentHash());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean verifySignature(CollectionChange change) {
        if (change.signature() == null || change.signature().length == 0) {return false;}
        PublicKey publicKey = identityProvider.resolvePublicKey(change.agentDid());
        if (publicKey == null) {return false;}
        try {
            Signature sig = Signature.getInstance("Ed25519");
            sig.initVerify(publicKey);
            sig.update(change.signedPayload());
            return sig.verify(change.signature());
        } catch (Exception e) {
            return false;
        }
    }

}

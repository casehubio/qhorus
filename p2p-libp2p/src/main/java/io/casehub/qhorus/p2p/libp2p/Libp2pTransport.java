package io.casehub.qhorus.p2p.libp2p;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.libp2p.core.Host;
import io.libp2p.core.PeerId;
import io.libp2p.core.crypto.PrivKey;
import io.libp2p.core.multiformats.Multiaddr;
import io.libp2p.core.pubsub.PubsubPublisherApi;
import io.libp2p.core.pubsub.PubsubSubscription;
import io.libp2p.core.pubsub.Topic;
import io.libp2p.pubsub.gossip.Gossip;
import io.netty.buffer.Unpooled;
import io.netty.util.ReferenceCountUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

public class Libp2pTransport implements TransportProvider {

    private static final Logger LOG = Logger.getLogger(Libp2pTransport.class.getName());
    private static final String TOPIC_PREFIX = "qhorus/channel/";

    private final String listenAddress;
    private final List<String> bootstrapPeers;
    private final boolean enableRelay;

    private Host host;
    private PrivKey privKey;
    private Gossip pubsub;
    private PubsubPublisherApi publisher;
    private Consumer<TransportMessage> messageHandler;
    private String localDid;
    private final ConcurrentMap<String, PeerId> didToPeerId = new ConcurrentHashMap<>();
    private final ConcurrentMap<PeerId, String> peerIdToDid = new ConcurrentHashMap<>();
    private final Set<String> subscribedTopics = new CopyOnWriteArraySet<>();
    private final ConcurrentMap<String, PubsubSubscription> subscriptions = new ConcurrentHashMap<>();
    private DirectMessageProtocol.DirectMessageBinding directProtocolBinding;
    private volatile boolean started = false;

    Libp2pTransport(String listenAddress, List<String> bootstrapPeers, boolean enableRelay) {
        this.listenAddress = listenAddress;
        this.bootstrapPeers = List.copyOf(bootstrapPeers);
        this.enableRelay = enableRelay;
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {
        if (started) {return;}
        this.messageHandler = messageHandler;
        this.localDid       = localPeer.did();

        Gossip gossip = new Gossip();
        this.pubsub = gossip;

        var directProtocol = new DirectMessageProtocol(messageHandler);
        directProtocolBinding = directProtocol.toBinding();

        host = new io.libp2p.core.dsl.HostBuilder(io.libp2p.core.dsl.HostBuilder.DefaultMode.Standard)
                       .listen(listenAddress)
                       .protocol(gossip)
                       .protocol(directProtocolBinding)
                       .build();

        host.start().join();
        privKey   = host.getPrivKey();
        publisher = gossip.createPublisher(privKey, 0L);

        subscribeTopic("control");

        started = true;
    }

    @Override
    public void send(PeerInfo target, TransportMessage message) {
        if (!started) {return;}
        PeerId peerId = didToPeerId.get(target.did());
        if (peerId == null) {return;}
        try {
            byte[] data    = serialize(message);
            var    promise = directProtocolBinding.dial(host, peerId);
            promise.getController().thenAccept(controller -> {
                controller.sendMessage(data);
                controller.close();
            }).exceptionally(e -> {
                LOG.log(Level.WARNING, "Failed to send direct message to " + target.did(), e);
                return null;
            });
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Failed to serialize message for " + target.did(), e);
        }
    }

    @Override
    public void broadcast(TransportMessage message) {
        if (!started) return;
        try {
            byte[] data = serialize(message);
            String channelId = extractChannelId(message);
            String topicName = channelId != null ? TOPIC_PREFIX + channelId : TOPIC_PREFIX + "control";
            publisher.publish(Unpooled.wrappedBuffer(data), new Topic(topicName));
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Failed to broadcast message", e);
        }
    }

    @Override
    public void stop() {
        if (!started) return;
        started = false;
        subscriptions.values().forEach(PubsubSubscription::unsubscribe);
        subscriptions.clear();
        subscribedTopics.clear();
        didToPeerId.clear();
        peerIdToDid.clear();
        if (host != null) {
            host.stop().join();
            host = null;
        }
    }

    public void subscribeTopic(String channelId) {
        if (!started && !channelId.equals("control")) return;
        String topicName = TOPIC_PREFIX + channelId;
        if (subscribedTopics.add(topicName)) {
            PubsubSubscription sub = pubsub.subscribe(msg -> {
                var buf = msg.getData();
                try {
                    byte[] data = new byte[buf.readableBytes()];
                    buf.readBytes(data);
                    TransportMessage transportMsg = deserialize(data);
                    if (msg.getFrom() != null) {
                        PeerId fromPeer = new PeerId(msg.getFrom());
                        registerPeerMapping(fromPeer, transportMsg.senderDid());
                    }
                    if (messageHandler != null) {
                        messageHandler.accept(transportMsg);
                    }
                } catch (Exception e) {
                    // silently drop malformed messages
                } finally {
                    ReferenceCountUtil.release(buf);
                }
            }, new Topic(topicName));
            subscriptions.put(topicName, sub);
        }
    }

    public void unsubscribeTopic(String channelId) {
        String topicName = TOPIC_PREFIX + channelId;
        subscribedTopics.remove(topicName);
        PubsubSubscription sub = subscriptions.remove(topicName);
        if (sub != null) {
            sub.unsubscribe();
        }
    }

    public boolean connectBootstrap(String multiaddr) {
        try {
            host.getNetwork().connect(new Multiaddr(multiaddr)).join();
            return true;
        } catch (Exception e) {
            LOG.warning("Failed to connect to bootstrap peer: " + multiaddr + " — " + e.getMessage());
            return false;
        }
    }

    public Host host() {
        return host;
    }

    public List<String> bootstrapPeers() {
        return bootstrapPeers;
    }

    ConcurrentMap<String, PeerId> didToPeerIdMap() {
        return didToPeerId;
    }

    private void registerPeerMapping(PeerId peerId, String did) {
        if (did != null && peerId != null) {
            didToPeerId.putIfAbsent(did, peerId);
            peerIdToDid.putIfAbsent(peerId, did);
        }
    }

    private String extractChannelId(TransportMessage message) {
        if ("GOSSIP_ENVELOPE".equals(message.type()) && message.payload().length > 0) {
            try {
                var envelope = io.casehub.qhorus.p2p.core.transport.GossipEnvelope.deserialize(message.payload());
                return envelope.channelId();
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    static byte[] serialize(TransportMessage msg) throws IOException {
        try (var bos = new ByteArrayOutputStream(); var oos = new ObjectOutputStream(bos)) {
            oos.writeUTF(msg.type());
            oos.writeInt(msg.payload().length);
            oos.write(msg.payload());
            oos.writeUTF(msg.senderDid());
            oos.flush();
            return bos.toByteArray();
        }
    }

    static TransportMessage deserialize(byte[] data) throws IOException {
        try (var bis = new ByteArrayInputStream(data); var ois = new ObjectInputStream(bis)) {
            String type = ois.readUTF();
            int len = ois.readInt();
            byte[] payload = ois.readNBytes(len);
            String senderDid = ois.readUTF();
            return new TransportMessage(type, payload, senderDid);
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String listenAddress = "/ip4/0.0.0.0/tcp/4001";
        private List<String> bootstrapPeers = List.of();
        private boolean enableRelay = true;

        Builder() {}

        public Builder listenAddress(String listenAddress) {
            this.listenAddress = listenAddress;
            return this;
        }

        public Builder bootstrapPeers(String... peers) {
            this.bootstrapPeers = List.of(peers);
            return this;
        }

        public Builder enableRelay(boolean enableRelay) {
            this.enableRelay = enableRelay;
            return this;
        }

        public Libp2pTransport build() {
            return new Libp2pTransport(listenAddress, bootstrapPeers, enableRelay);
        }
    }
}

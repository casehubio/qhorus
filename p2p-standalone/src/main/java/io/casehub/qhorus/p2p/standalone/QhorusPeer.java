package io.casehub.qhorus.p2p.standalone;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.spi.ChannelProtocol;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.collection.CollectionBuilder;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.core.mesh.ChannelRegistry;
import io.casehub.qhorus.p2p.core.mesh.CollectionRegistry;
import io.casehub.qhorus.p2p.core.peer.DeparturePolicy;
import io.casehub.qhorus.p2p.core.peer.PeerLifecycle;
import io.casehub.qhorus.p2p.core.peer.PeerState;
import io.casehub.qhorus.p2p.core.transport.GossipEnvelope;
import io.casehub.qhorus.p2p.core.transport.MessageDispatcher;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannel;
import io.casehub.qhorus.p2p.standalone.channel.P2PChannelMetadata;
import io.casehub.qhorus.p2p.standalone.enforcement.P2PProtocolEnforcer;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import io.casehub.qhorus.p2p.trust.P2PTrustPolicy;
import io.casehub.qhorus.p2p.trust.TrustProjection;
import io.casehub.qhorus.p2p.trust.TrustState;
import io.casehub.qhorus.p2p.trust.TrustTier;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;
import io.casehub.qhorus.p2p.trust.VouchPolicy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Logger;

/**
 * Standalone P2P peer — no CDI, no Quarkus, no container.
 *
 * <p><b>Security constraint (Phase 3):</b> P2P standalone provides no
 * payload confidentiality. All peers in a channel receive all gossip
 * entries including full payload content. Use only in trusted-peer meshes
 * (known operators). Do not place sensitive payloads in channels with
 * untrusted peers. Per-channel encryption is planned for Phase 5+.</p>
 */
public class QhorusPeer {

    private static final Logger LOG = Logger.getLogger(QhorusPeer.class.getName());

    private final PeerIdentity peerIdentity;
    private final PeerIdentityProvider identityProvider;
    private final TransportProvider transport;
    private final DiscoveryProvider discovery;
    private final List<String> capabilities;

    private final PeerLifecycle lifecycle;
    private final EventLog controlLog;
    private final ChannelRegistry channelRegistry;
    private final P2PProtocolEnforcer enforcer;

    private final Map<String, EventLog> channelLogs = new ConcurrentHashMap<>();
    private final Map<String, P2PChannel> channels = new ConcurrentHashMap<>();
    private final MessageDispatcher messageDispatcher = new MessageDispatcher();
    private final CollectionRegistry collectionRegistry;
    private final Map<String, io.casehub.qhorus.p2p.api.collection.ReplicatedCollection<?, ?>> registeredCollections = new ConcurrentHashMap<>();
    private final Map<String, io.casehub.qhorus.p2p.core.collection.GossipReplicationStrategy> collectionStrategies = new ConcurrentHashMap<>();
    private final TrustState trustState;
    private final TrustProjection trustProjection;
    private final P2PTrustPolicy trustPolicy;
    private final io.casehub.qhorus.p2p.api.federation.FederationProvider federationProvider;

    private BiConsumer<String, EventLogEntry> broadcaster;
    private ScheduledExecutorService scheduler;

    private QhorusPeer(PeerIdentity peerIdentity, TransportProvider transport,
                       DiscoveryProvider discovery, List<String> capabilities,
                       Map<String, ChannelProtocol> protocols,
                       TrustTierConfig tierConfig, TrustTier defaultTrustFloor,
                       io.casehub.qhorus.p2p.api.federation.FederationProvider federationProvider) {
        this.peerIdentity = peerIdentity;
        this.identityProvider = new Ed25519Identity();
        this.transport = transport;
        this.discovery = discovery;
        this.capabilities = List.copyOf(capabilities);

        this.lifecycle = new PeerLifecycle(peerIdentity.did(),
                DeparturePolicy.defaults());
        this.controlLog = new EventLog(identityProvider);
        this.channelRegistry = new ChannelRegistry(controlLog);
        this.collectionRegistry = new CollectionRegistry(controlLog);
        this.enforcer = new P2PProtocolEnforcer(protocols != null ? protocols : Map.of());

        if (tierConfig != null) {
            this.trustState = new TrustState();
            this.trustProjection = new TrustProjection(new VouchPolicy(), tierConfig);
            this.trustPolicy = new P2PTrustPolicy(trustState, tierConfig,
                    defaultTrustFloor != null ? defaultTrustFloor : TrustTier.T0);
        } else {
            this.trustState = null;
            this.trustProjection = null;
            this.trustPolicy = null;
        }
        this.federationProvider = federationProvider;
    }

    public static Builder builder() {
        return new Builder();
    }

    public PeerIdentity identity() {
        return peerIdentity;
    }

    public PeerState state() {
        return lifecycle.state();
    }

    public TrustState trustState() {
        return trustState;
    }


    public void start() {
        try {
            PeerInfo localPeer = new PeerInfo(peerIdentity.did(), "", 0, capabilities);

            this.broadcaster = (channelId, entry) -> {
                var envelope = new GossipEnvelope(channelId, entry);
                transport.broadcast(new TransportMessage(
                        "GOSSIP_ENVELOPE", envelope.serialize(), entry.agentDid()));
            };

            messageDispatcher.register("GOSSIP_ENVELOPE", this::handleGossipEnvelope);
            messageDispatcher.register("COLLECTION_CHANGE", this::handleCollectionChange);
            transport.start(localPeer, this::handleIncomingTransport);

            discovery.start(localPeer,
                            joined -> lifecycle.onDiscovered(),
                            left -> {});

            lifecycle.onDiscovered();

            List<PeerInfo> peers     = discovery.activePeers();
            boolean        isFounder = peers.isEmpty();

            if (isFounder) {
                appendControlEntry(EventDomain.METADATA, "MESH_CREATED", peerIdentity.did());
            }

            channelRegistry.replayFrom(controlLog);
            collectionRegistry.replayFrom(controlLog);

            scheduler = Executors.newScheduledThreadPool(2);

            lifecycle.onSyncComplete();
        } catch (Exception e) {
            throw new PeerStartupException("Failed to start peer: " + peerIdentity.did(), e);
        }
    }

    public void stop() {
        lifecycle.onGracefulShutdown();

        if (scheduler != null) {
            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                scheduler.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        try {
            transport.stop();
        } catch (Exception e) {
            LOG.warning("Transport stop failed: " + e.getMessage());
        }

        try {
            discovery.stop();
        } catch (Exception e) {
            LOG.warning("Discovery stop failed: " + e.getMessage());
        }

        lifecycle.onCommitmentsTransferred();
    }

    public P2PChannel createChannel(String name, ChannelSemantic semantic) {
        channelRegistry.createChannel(name, semantic, peerIdentity);
        P2PChannelMetadata metadata = P2PChannelMetadata.simple(name, semantic);
        return getOrCreateChannel(name, metadata);
    }

    public P2PChannel createChannel(String name, P2PChannelMetadata metadata) {
        channelRegistry.createChannel(name, metadata.semantic(), peerIdentity);
        return getOrCreateChannel(name, metadata);
    }

    public P2PChannel join(String name) {
        var channelEvent = channelRegistry.findByName(name);
        if (channelEvent.isEmpty()) {
            throw new ChannelNotFoundException(name);
        }
        P2PChannelMetadata metadata = P2PChannelMetadata.simple(name, channelEvent.get().semantic());
        return getOrCreateChannel(name, metadata);
    }

    public void leave(String name) {
        channels.remove(name);
        channelLogs.remove(name);
    }

    public boolean isAddressedToMe(MessagePayload payload) {
        if (payload.target() == null) return false;
        if (payload.target().equals(peerIdentity.did())) return true;
        for (String cap : capabilities) {
            if (payload.target().equals("role:" + cap)) return true;
        }
        return false;
    }

    public List<String> capabilities() {
        return capabilities;
    }

    public java.util.List<io.casehub.qhorus.p2p.core.mesh.ChannelCreatedEvent> channels() {
        return channelRegistry.allChannels();
    }

    public void emergencySuspend(String federationId) {
        appendControlEntry(EventDomain.METADATA, "EMERGENCY_SUSPEND",
                           "{\"federationId\":\"" + federationId + "\"}");
    }


    public <K, V> CollectionBuilder<K, V> collection(String name) {
        return CollectionBuilder.<K, V>named(name)
                                .identity(peerIdentity)
                                .eventLog(controlLog)
                                .onBuild(record -> {
                                    registeredCollections.put(name, record.collection());
                                    if (record.strategy() != null) {
                                        collectionStrategies.put(name, record.strategy());
                                    }
                                    collectionRegistry.createCollection(name, record.descriptor().semantic(),
                                                                        record.descriptor().audited(), "default", peerIdentity);
                                });
    }

    public Map<String, io.casehub.qhorus.p2p.api.collection.ReplicatedCollection<?, ?>> registeredCollections() {
        return Map.copyOf(registeredCollections);
    }

    public List<String> registeredCollectionNames() {
        return List.copyOf(registeredCollections.keySet());
    }


    private P2PChannel getOrCreateChannel(String name, P2PChannelMetadata metadata) {
        return channels.computeIfAbsent(name, n -> {
            EventLog log = channelLogs.computeIfAbsent(n, k -> new EventLog(identityProvider));
            log.addEquivocationListener(this::handleEquivocationProof);
            if (trustPolicy != null) {
                if (metadata.trustFloor() != null) {
                    trustPolicy.setChannelTrustFloor(name, metadata.trustFloor());
                }
                log.addListener(entry -> trustProjection.apply(trustState, entry));
            }
            return new P2PChannel(n, metadata, log, broadcaster, peerIdentity, enforcer,
                    () -> capabilities, trustPolicy);
        });
    }

    private void appendControlEntry(EventDomain domain, String eventType, String payload) {
        var chain = controlLog.entriesForAgent(peerIdentity.did());
        MerkleHash prevHash = chain.isEmpty() ? MerkleHash.genesis() : chain.get(chain.size() - 1).hash();
        long seq = chain.size() + 1;
        EventLogEntry entry = EventLogEntry.create(prevHash,
                VectorClock.of(Map.of(peerIdentity.did(), seq)),
                peerIdentity.did(),
                HybridLogicalClock.of(System.currentTimeMillis(), 0),
                domain, eventType, payload,
                peerIdentity.keyPair().getPrivate());
        controlLog.append(entry);
    }

    private void handleEquivocationProof(io.casehub.qhorus.p2p.core.log.EquivocationProof proof) {
        String payload;
        try {
            payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                    Map.of("equivocatingDid", proof.equivocatingDid(),
                           "forkPoint", proof.forkPoint().toString(),
                           "detectorDid", proof.detectorDid()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            payload = "{\"equivocatingDid\":\"" + proof.equivocatingDid() + "\"}";
        }
        appendControlEntry(EventDomain.METADATA, "EQUIVOCATION_PROOF", payload);
    }


    private void handleIncomingTransport(TransportMessage msg) {
        messageDispatcher.handleIncoming(msg);
    }

    private void handleGossipEnvelope(TransportMessage msg) {
        try {
            var      envelope = io.casehub.qhorus.p2p.core.transport.GossipEnvelope.deserialize(msg.payload());
            EventLog log      = channelLogs.get(envelope.channelId());
            if (log != null) {
                var result = log.append(envelope.entry());
                if (result.status() == io.casehub.qhorus.p2p.core.log.AppendResult.Status.EQUIVOCATION_DETECTED) {
                    handleEquivocationProof(result.equivocationProof());
                }
            }
        } catch (Exception e) {
            // deserialization failure
        }
    }

    private void handleCollectionChange(TransportMessage message) {
        try {
            var    envelope       = io.casehub.qhorus.p2p.core.collection.CollectionEnvelope.deserialize(message.payload());
            String collectionName = envelope.change().collectionName();
            var    strategy       = collectionStrategies.get(collectionName);
            if (strategy != null) {
                strategy.handleIncoming(message);
            }
        } catch (Exception e) {
            // corrupt envelope — silently ignore
        }
    }

    void handleIncomingForTest(TransportMessage message) {
        handleIncomingTransport(message);
    }


    public static final class Builder {
        private PeerIdentity identity;
        private TransportProvider transport;
        private DiscoveryProvider discovery;
        private List<String> capabilities = List.of();
        private Map<String, ChannelProtocol> protocols;
        private TrustTierConfig trustTierConfig;
        private TrustTier defaultTrustFloor;
        private io.casehub.qhorus.p2p.api.federation.FederationProvider federationProvider;


        private Builder() {}

        public Builder identity(PeerIdentity identity) {
            this.identity = identity;
            return this;
        }

        public Builder transport(TransportProvider transport) {
            this.transport = transport;
            return this;
        }

        public Builder discovery(DiscoveryProvider discovery) {
            this.discovery = discovery;
            return this;
        }

        public Builder capabilities(String... capabilities) {
            this.capabilities = Arrays.asList(capabilities);
            return this;
        }

        public Builder protocols(Map<String, ChannelProtocol> protocols) {
            this.protocols = protocols;
            return this;
        }

        public Builder trustConfig(TrustTierConfig config) {
            this.trustTierConfig = config;
            return this;
        }

        public Builder defaultTrustFloor(TrustTier floor) {
            this.defaultTrustFloor = floor;
            return this;
        }

        public Builder federationProvider(io.casehub.qhorus.p2p.api.federation.FederationProvider provider) {
            this.federationProvider = provider;
            return this;
        }


        public QhorusPeer build() {
            if (identity == null) {
                throw new IllegalArgumentException("PeerIdentity is required");
            }
            if (transport == null) {
                throw new IllegalArgumentException("TransportProvider is required");
            }
            if (discovery == null) {
                discovery = deriveDiscovery(transport);
            }
            return new QhorusPeer(identity, transport, discovery, capabilities, protocols,
                    trustTierConfig, defaultTrustFloor, federationProvider);
        }

        private DiscoveryProvider deriveDiscovery(TransportProvider transport) {
            try {
                Class<?> jGroupsTransportClass = Class.forName("io.casehub.qhorus.p2p.jgroups.JGroupsTransport");
                if (jGroupsTransportClass.isInstance(transport)) {
                    Class<?> jGroupsDiscoveryClass = Class.forName("io.casehub.qhorus.p2p.jgroups.JGroupsDiscovery");
                    return (DiscoveryProvider) jGroupsDiscoveryClass
                                                       .getConstructor(jGroupsTransportClass)
                                                       .newInstance(transport);
                }
            } catch (ClassNotFoundException e) {
                // JGroups not on classpath
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to auto-derive JGroupsDiscovery", e);
            }
            try {
                Class<?> libp2pTransportClass = Class.forName("io.casehub.qhorus.p2p.libp2p.Libp2pTransport");
                if (libp2pTransportClass.isInstance(transport)) {
                    Class<?> libp2pDiscoveryClass = Class.forName("io.casehub.qhorus.p2p.libp2p.Libp2pDiscovery");
                    return (DiscoveryProvider) libp2pDiscoveryClass
                                                       .getConstructor(libp2pTransportClass)
                                                       .newInstance(transport);
                }
            } catch (ClassNotFoundException e) {
                // libp2p not on classpath
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to auto-derive Libp2pDiscovery", e);
            }
            try {
                Class<?> i2pTransportClass = Class.forName("io.casehub.qhorus.p2p.i2p.I2pTransport");
                if (i2pTransportClass.isInstance(transport)) {
                    Class<?> i2pDiscoveryClass = Class.forName("io.casehub.qhorus.p2p.i2p.I2pDiscovery");
                    return (DiscoveryProvider) i2pDiscoveryClass
                                                       .getConstructor(i2pTransportClass)
                                                       .newInstance(transport);
                }
            } catch (ClassNotFoundException e) {
                // I2P not on classpath
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to auto-derive I2pDiscovery", e);
            }
            throw new IllegalArgumentException(
                    "No DiscoveryProvider set and cannot auto-derive one for transport type: " +
                    transport.getClass().getName());
        }
    }
}

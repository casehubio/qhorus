package io.casehub.qhorus.p2p.standalone.channel;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.ObligorTrustContext;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.log.EventLogProjection;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.standalone.enforcement.P2PProtocolEnforcer;
import io.casehub.qhorus.p2p.standalone.enforcement.ProtocolViolationException;
import io.casehub.qhorus.p2p.standalone.message.MessagePayload;
import io.casehub.qhorus.p2p.standalone.message.P2PMessage;
import io.casehub.qhorus.p2p.standalone.projection.EnhancedCommitmentProjection;
import io.casehub.qhorus.p2p.trust.P2PTrustPolicy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class P2PChannel {

    private final String channelId;
    private final P2PChannelMetadata metadata;
    private final EventLog eventLog;
    private final BiConsumer<String, EventLogEntry> broadcaster;
    private final PeerIdentity peerIdentity;
    private final P2PProtocolEnforcer enforcer;
    private final Supplier<List<String>> capabilitiesSupplier;
    private final P2PTrustPolicy trustPolicy;

    private final AtomicLong sequenceCounter = new AtomicLong(0);
    private volatile HybridLogicalClock hlc = HybridLogicalClock.of(0, 0);
    private volatile MerkleHash lastHash = MerkleHash.genesis();
    private final Object dispatchLock = new Object();

    private final List<Consumer<EventLogEntry>> entryListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<P2PMessage>> messageListeners = new CopyOnWriteArrayList<>();

    public P2PChannel(String channelId, P2PChannelMetadata metadata, EventLog eventLog,
                      BiConsumer<String, EventLogEntry> broadcaster, PeerIdentity peerIdentity,
                      P2PProtocolEnforcer enforcer, Supplier<List<String>> capabilitiesSupplier,
                      P2PTrustPolicy trustPolicy) {
        this.channelId = channelId;
        this.metadata = metadata;
        this.eventLog = eventLog;
        this.broadcaster = broadcaster;
        this.peerIdentity = peerIdentity;
        this.enforcer = enforcer;
        this.capabilitiesSupplier = capabilitiesSupplier;
        this.trustPolicy = trustPolicy;

        eventLog.addListener(this::onEntryAppended);
    }

    public String name() {
        return channelId;
    }

    public ChannelSemantic semantic() {
        return metadata.semantic();
    }

    public void sendCommand(String target, String content) {
        enforceTrust(target);
        String correlationId = UUID.randomUUID().toString();
        MessagePayload payload = new MessagePayload(target, correlationId, content, Map.of());
        enforceProtocol(MessageType.COMMAND, payload);

        synchronized (dispatchLock) {
            EventLogEntry messageEntry = createAndAppend(EventDomain.MESSAGE, "COMMAND", payload.toJson());
            String commitmentPayload = correlationId + "|OPEN|" + target;
            EventLogEntry commitmentEntry = createAndAppend(EventDomain.COMMITMENT, "STATE_CHANGE", commitmentPayload);
            gossip(messageEntry);
            gossip(commitmentEntry);
        }
    }

    public void sendQuery(String target, String content) {
        String correlationId = UUID.randomUUID().toString();
        MessagePayload payload = new MessagePayload(target, correlationId, content, Map.of());
        enforceProtocol(MessageType.QUERY, payload);

        synchronized (dispatchLock) {
            EventLogEntry messageEntry = createAndAppend(EventDomain.MESSAGE, "QUERY", payload.toJson());
            String commitmentPayload = correlationId + "|OPEN|" + target;
            EventLogEntry commitmentEntry = createAndAppend(EventDomain.COMMITMENT, "STATE_CHANGE", commitmentPayload);
            gossip(messageEntry);
            gossip(commitmentEntry);
        }
    }

    public void respond(String correlationId, String content) {
        MessagePayload payload = new MessagePayload(null, correlationId, content, Map.of());
        enforceProtocol(MessageType.RESPONSE, payload);

        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(EventDomain.MESSAGE, "RESPONSE", payload.toJson());
            gossip(entry);
        }
    }

    public void sendStatus(String correlationId, String content) {
        MessagePayload payload = new MessagePayload(null, correlationId, content, Map.of());
        enforceProtocol(MessageType.STATUS, payload);

        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(EventDomain.MESSAGE, "STATUS", payload.toJson());
            gossip(entry);
        }
    }

    public void decline(String correlationId, String content) {
        MessagePayload payload = new MessagePayload(null, correlationId, content, Map.of());
        enforceProtocol(MessageType.DECLINE, payload);

        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(EventDomain.MESSAGE, "DECLINE", payload.toJson());
            gossip(entry);
        }
    }

    public String createCommitment(String obligorDid) {
        String commitmentId = UUID.randomUUID().toString();
        String payload = commitmentId + "|OPEN|" + obligorDid;
        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(EventDomain.COMMITMENT, "STATE_CHANGE", payload);
            gossip(entry);
        }
        return commitmentId;
    }

    public void acknowledgeCommitment(String commitmentId) {
        guardTerminalState(commitmentId);
        String payload = commitmentId + "|ACKNOWLEDGED|" + peerIdentity.did();
        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(EventDomain.COMMITMENT, "STATE_CHANGE", payload);
            gossip(entry);
        }
    }

    public void fulfillCommitment(String commitmentId) {
        guardTerminalState(commitmentId);
        String payload = commitmentId + "|FULFILLED|" + peerIdentity.did();
        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(EventDomain.COMMITMENT, "STATE_CHANGE", payload);
            gossip(entry);
        }
    }

    public void declineCommitment(String commitmentId) {
        guardTerminalState(commitmentId);
        String payload = commitmentId + "|DECLINED|" + peerIdentity.did();
        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(EventDomain.COMMITMENT, "STATE_CHANGE", payload);
            gossip(entry);
        }
    }

    public CommitmentState commitmentState(String commitmentId) {
        var commitments = eventLog.project(new EnhancedCommitmentProjection(channelId));
        var commitment = commitments.get(commitmentId);
        return commitment != null ? commitment.state() : null;
    }

    public void dispatch(EventDomain domain, String eventType, String payload) {
        synchronized (dispatchLock) {
            EventLogEntry entry = createAndAppend(domain, eventType, payload);
            gossip(entry);
        }
    }

    public void subscribe(Consumer<EventLogEntry> listener) {
        entryListeners.add(listener);
    }

    public void subscribeMessages(Consumer<P2PMessage> listener) {
        messageListeners.add(listener);
    }

    public List<EventLogEntry> entries() {
        return eventLog.causalOrder();
    }

    public <S> S project(EventLogProjection<S> projection) {
        return eventLog.project(projection);
    }

    private void enforceProtocol(MessageType type, MessagePayload payload) {
        List<DispatchAdvisory> advisories = enforcer.evaluate(
                metadata, eventLog, peerIdentity.did(), type, payload, capabilitiesSupplier);
        if (enforcer.hasBlockingAdvisory(advisories)) {
            throw new ProtocolViolationException(advisories);
        }
    }

    private void enforceTrust(String target) {
        if (trustPolicy == null) {return;}
        var ctx = new ObligorTrustContext(target, null, channelId);
        if (!trustPolicy.permits(ctx)) {
            var record      = trustPolicy.trustState().forDid(target);
            var obligorTier = record.tier(trustPolicy.tierConfig());
            var floor       = trustPolicy.floorForChannel(channelId);
            throw new TrustRejectionException(target, obligorTier, floor);
        }
    }


    private EventLogEntry createAndAppend(EventDomain domain, String eventType, String payload) {
        long seq = sequenceCounter.incrementAndGet();
        VectorClock clock = VectorClock.of(Map.of(peerIdentity.did(), seq));
        hlc = hlc.send(System.currentTimeMillis());
        EventLogEntry entry = EventLogEntry.create(
                lastHash, clock, peerIdentity.did(), hlc,
                domain, eventType, payload,
                peerIdentity.keyPair().getPrivate());
        eventLog.append(entry);
        lastHash = entry.hash();
        return entry;
    }

    private void gossip(EventLogEntry entry) {
        if (broadcaster != null) {
            broadcaster.accept(channelId, entry);
        }
    }

    private void guardTerminalState(String commitmentId) {
        CommitmentState current = commitmentState(commitmentId);
        if (current != null && current.isTerminal()) {
            throw new IllegalStateException(
                    "Commitment " + commitmentId + " is in terminal state " + current);
        }
    }

    private void onEntryAppended(EventLogEntry entry) {
        for (var listener : entryListeners) {
            listener.accept(entry);
        }
        if (entry.domain() == EventDomain.MESSAGE) {
            try {
                MessagePayload payload = MessagePayload.fromJson(entry.payload());
                P2PMessage message = new P2PMessage(
                        entry.agentDid(), entry.eventType(), payload,
                        Instant.ofEpochMilli(entry.timestamp().physicalMs()));
                for (var listener : messageListeners) {
                    listener.accept(message);
                }
            } catch (Exception ignored) {
            }
        }
    }
}

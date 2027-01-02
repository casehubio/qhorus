package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.sync.AntiEntropyProtocol;
import io.casehub.qhorus.p2p.standalone.QhorusPeer;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;


public class SimulatedNetwork {

    private final Map<String, PeerRecord> peers = new LinkedHashMap<>();
    private final Set<String> partitioned = new HashSet<>();
    private final Ed25519Identity sharedIdentity = new Ed25519Identity();

    public record PeerRecord(
            String name,
            QhorusPeer peer,
            SimulatedTransport transport,
            SimulatedDiscovery discovery
    ) {}

    public QhorusPeer addPeer(String name, String... capabilities) {
        return addPeer(name, null, capabilities);
    }

    public QhorusPeer addPeer(String name, TrustTierConfig trustConfig,
                              String... capabilities) {
        var transport = new SimulatedTransport(name);
        var discovery = new SimulatedDiscovery();
        var identity = sharedIdentity.generate();

        var builder = QhorusPeer.builder()
                .identity(identity)
                .transport(transport)
                .discovery(discovery)
                .capabilities(capabilities);

        if (trustConfig != null) {
            builder.trustConfig(trustConfig);
        }

        var peer = builder.build();
        var record = new PeerRecord(name, peer, transport, discovery);
        peers.put(identity.did(), record);

        var newPeerInfo = new PeerInfo(identity.did(), "", 0,
                List.of(capabilities));
        for (var existing : peers.values()) {
            if (!existing.peer().identity().did().equals(identity.did())) {
                existing.discovery().addPeer(newPeerInfo);
                discovery.addPeer(new PeerInfo(
                        existing.peer().identity().did(), "", 0,
                        existing.peer().capabilities()));
            }
        }

        return peer;
    }

    public void startAll() {
        peers.values().forEach(r -> r.peer().start());
    }

    public void stopAll() {
        peers.values().forEach(r -> r.peer().stop());
    }

    public QhorusPeer peer(String name) {
        return peers.values().stream()
                .filter(r -> r.name().equals(name))
                .findFirst()
                .map(PeerRecord::peer)
                .orElseThrow(() -> new NoSuchElementException(
                        "No peer named: " + name));
    }

    public SimulatedTransport transport(String name) {
        return findByName(name).transport();
    }


    public void deliverAll() {
        boolean delivered;
        do {
            delivered = false;
            for (var sender : List.copyOf(peers.values())) {
                var messages = sender.transport().drainOutbox();
                for (var msg : messages) {
                    for (var receiver : peers.values()) {
                        if (receiver == sender) continue;
                        String senderDid = sender.peer().identity().did();
                        String receiverDid = receiver.peer().identity().did();
                        if (partitioned.contains(senderDid)
                            || partitioned.contains(receiverDid)) {
                            continue;
                        }
                        receiver.transport().deliver(msg);
                        delivered = true;
                    }
                }
            }
        } while (delivered);
    }

    public void deliverTo(String name) {
        var target = findByName(name);
        String targetDid = target.peer().identity().did();
        if (partitioned.contains(targetDid)) return;

        for (var sender : List.copyOf(peers.values())) {
            if (sender == target) continue;
            String senderDid = sender.peer().identity().did();
            if (partitioned.contains(senderDid)) continue;
            var messages = sender.transport().drainOutbox();
            for (var msg : messages) {
                target.transport().deliver(msg);
            }
        }
    }

    public void deliverDirect(String name, TransportMessage message) {
        findByName(name).transport().deliver(message);
    }


    public void partition(String name) {
        partitioned.add(findByName(name).peer().identity().did());
    }

    public void heal(String name) {
        partitioned.remove(findByName(name).peer().identity().did());
    }

    public void runAntiEntropy() {
        var connectedPeers = peers.values().stream()
                .filter(r -> !partitioned.contains(r.peer().identity().did()))
                .toList();
        Set<String> channels = new HashSet<>();
        for (var r : connectedPeers) {
            for (var ch : r.peer().channels()) {
                channels.add(ch.channelName());
            }
        }
        for (String ch : channels) {
            runAntiEntropy(ch);
        }
    }

    public void runAntiEntropy(String channelId) {
        var connectedPeers = peers.values().stream()
                .filter(r -> !partitioned.contains(r.peer().identity().did()))
                .filter(r -> r.peer().channelLogForTest(channelId) != null)
                .toList();

        boolean synced;
        do {
            synced = false;
            for (int i = 0; i < connectedPeers.size(); i++) {
                for (int j = i + 1; j < connectedPeers.size(); j++) {
                    if (syncPair(connectedPeers.get(i), connectedPeers.get(j),
                                 channelId)) {
                        synced = true;
                    }
                }
            }
        } while (synced);
    }

    private boolean syncPair(PeerRecord a, PeerRecord b, String channelId) {
        EventLog logA = a.peer().channelLogForTest(channelId);
        EventLog logB = b.peer().channelLogForTest(channelId);
        if (logA == null || logB == null) return false;

        boolean changed = false;

        var antiA = new AntiEntropyProtocol(logA, a.peer().identity().did());
        var antiB = new AntiEntropyProtocol(logB, b.peer().identity().did());

        var requestFromB = antiB.createSyncRequest();
        if (antiA.needsSync(requestFromB)) {
            var response = antiA.handleSyncRequest(requestFromB);
            int applied = antiB.applySyncResponse(response);
            if (applied > 0) changed = true;
        }

        var requestFromA = antiA.createSyncRequest();
        if (antiB.needsSync(requestFromA)) {
            var response = antiB.handleSyncRequest(requestFromA);
            int applied = antiA.applySyncResponse(response);
            if (applied > 0) changed = true;
        }

        return changed;
    }

    public void assertConverged(String channelId) {
        var connectedPeers = peers.values().stream()
                                  .filter(r -> !partitioned.contains(r.peer().identity().did()))
                                  .filter(r -> r.peer().channelLogForTest(channelId) != null)
                                  .toList();

        if (connectedPeers.size() < 2) {return;}

        var referenceLog = connectedPeers.get(0).peer()
                                         .channelLogForTest(channelId);
        var referenceEntries = referenceLog.causalOrder();

        for (int i = 1; i < connectedPeers.size(); i++) {
            var otherLog = connectedPeers.get(i).peer()
                                         .channelLogForTest(channelId);
            var otherEntries = otherLog.causalOrder();

            if (otherEntries.size() != referenceEntries.size()) {
                throw new AssertionError(String.format(
                        "Peer %s has %d entries but %s has %d on channel %s",
                        connectedPeers.get(0).name(), referenceEntries.size(),
                        connectedPeers.get(i).name(), otherEntries.size(),
                        channelId));
            }

            for (int e = 0; e < referenceEntries.size(); e++) {
                if (!otherEntries.get(e).hash().equals(referenceEntries.get(e).hash())) {
                    throw new AssertionError(String.format(
                            "Entry %d hash mismatch on channel %s between %s and %s",
                            e, channelId,
                            connectedPeers.get(0).name(),
                            connectedPeers.get(i).name()));
                }
            }
        }
    }

    private PeerRecord findByName(String name) {
        return peers.values().stream()
                .filter(r -> r.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException(
                        "No peer named: " + name));
    }
}

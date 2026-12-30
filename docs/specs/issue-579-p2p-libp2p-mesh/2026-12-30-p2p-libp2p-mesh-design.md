# P2P Phase 6: Internet-wide Mesh via libp2p — Design Specification

**Branch:** issue-579-p2p-libp2p-mesh
**Date:** 2026-12-30
**Issue:** casehubio/qhorus#579
**Status:** Draft

---

## 1. Goal

Agents behind NATs and firewalls join the P2P mesh. The mesh works across
the internet, not just LAN. This is achieved by implementing `TransportProvider`
and `DiscoveryProvider` via jvm-libp2p, adding NAT traversal, DHT-based
discovery, GossipSub message propagation, and Noise encryption.

## 2. Scope

### In scope

- `p2p-libp2p` Maven module: `Libp2pTransport` and `Libp2pDiscovery`
- Lift `GossipAdapter` and `AntiEntropyProtocol` from `p2p-jgroups` to `p2p-core`
- GossipSub topic-per-channel mapping
- NAT traversal via Circuit Relay v2 and AutoNAT
- Kademlia DHT for peer discovery
- Bootstrap peer list configuration
- Noise protocol encryption (libp2p built-in)
- Standalone builder auto-derivation for libp2p transport

### Out of scope

- Tor/pseudonymous transport (Phase 8, #584)
- Relay node bridge adapter (hybrid topology — existing mesh module concern)
- Per-channel encryption beyond transport-level Noise
- Custom libp2p protocol registration

## 3. Architecture

### Module position

```
p2p-api
  ↑
p2p-core  ← GossipAdapter, AntiEntropyProtocol lifted here (D4)
  ↑               ↑
p2p-jgroups    p2p-libp2p (NEW)
  ↑               ↑
p2p-standalone
  ↑
p2p-quarkus
```

`p2p-libp2p` depends on `p2p-core` and `jvm-libp2p`. It is a normal module
in the reactor build — no profile gate (D3).

### Classes

| Class | Implements | Responsibility |
|-------|-----------|----------------|
| `Libp2pTransport` | `TransportProvider` | Wraps jvm-libp2p Host. Manages GossipSub topics. Handles send/broadcast/start/stop. |
| `Libp2pDiscovery` | `DiscoveryProvider` | Wraps Kademlia DHT + mDNS fallback. Connects to bootstrap peers. Tracks membership. |

### Refactored classes (D4)

| Class | From | To | Change |
|-------|------|----|--------|
| `GossipAdapter` | `p2p-jgroups` | `p2p-core` | Replace `JGroupsTransport` reference with `TransportProvider` |
| `AntiEntropyProtocol` | `p2p-jgroups` | `p2p-core` | Already transport-neutral; move package only |

The `p2p-jgroups` module retains no copies — the core versions are used directly.

## 4. Libp2pTransport

### Lifecycle

```java
public class Libp2pTransport implements TransportProvider {

    // start(): create libp2p Host with:
    //   - TCP + QUIC transports
    //   - Noise encryption
    //   - yamux multiplexing
    //   - Circuit Relay v2 (if enabled)
    //   - AutoNAT
    //   - GossipSub router
    // Listen on configured multiaddr
    // Register stream handler for direct messages

    // send(): open direct stream to target peer via PeerId
    // broadcast(): publish to GossipSub topic for the channel
    // stop(): close Host
}
```

### GossipSub topic mapping (D1)

Each Qhorus channel maps to a GossipSub topic: `qhorus/channel/<channelId>`.

- `peer.createChannel("project-alpha", APPEND)` → subscribe to topic
  `qhorus/channel/project-alpha`
- `peer.leave("project-alpha")` → unsubscribe from topic
- Mesh control log uses topic `qhorus/control`

GossipSub manages mesh optimization per topic (grafting/pruning peers,
eager vs lazy forwarding). Peers only receive entries for channels they
have joined.

### Addressing (D2)

libp2p multiaddrs are stored in `PeerInfo.address()`. The `port` field
is set to 0 (unused). Transport implementations parse the address format
they understand.

```java
// libp2p peer
new PeerInfo(did, "/ip4/192.168.1.5/tcp/4001/p2p/QmPeer...", 0, capabilities)

// JGroups peer (unchanged)
new PeerInfo(did, "", 0, capabilities)
```

### DID-to-PeerId mapping

libp2p identifies peers by `PeerId` (derived from the peer's public key).
Qhorus identifies peers by DID (`did:key:z6Mk...`). Both are derived from
Ed25519 public keys but use different encodings.

`Libp2pTransport` maintains a bidirectional `ConcurrentHashMap<String, PeerId>`
mapping DID ↔ PeerId. The mapping is established during the DID announce
handshake (same `_DID_ANNOUNCE` pattern as JGroups, sent as a direct stream
message on first connection).

### Serialization

`TransportMessage` serialization uses the same format as JGroups (type +
payload length + payload + senderDid). GossipSub messages carry this as
their data payload. No protobuf or additional framing — the existing
format is sufficient and keeps the transport interchangeable.

## 5. Libp2pDiscovery

### Bootstrap (D6)

On `start()`:
1. Connect to each bootstrap peer multiaddr from config
2. If all bootstrap peers are unreachable, throw `PeerStartupException`
3. Start Kademlia DHT in client mode
4. Periodically run `findPeers()` to discover new mesh members
5. Fire `onPeerJoined` / `onPeerLeft` callbacks

### Configuration

| Property | Default | Purpose |
|----------|---------|---------|
| `casehub.qhorus.p2p.libp2p.listen-address` | `/ip4/0.0.0.0/tcp/4001` | Local listen multiaddr |
| `casehub.qhorus.p2p.libp2p.bootstrap-peers` | (none, required) | Comma-separated bootstrap multiaddrs |
| `casehub.qhorus.p2p.libp2p.enable-relay` | `true` | Circuit Relay v2 for NAT traversal |
| `casehub.qhorus.p2p.libp2p.enable-dht` | `true` | Kademlia DHT for peer discovery |

### NAT traversal

Circuit Relay v2 is enabled by default. When a peer detects (via AutoNAT)
that it is behind a NAT, it registers with relay peers. Other peers reach
it through the relay. Hole punching is attempted first; relay is the fallback.

Peers that cannot hole-punch and have no relay available operate in
direct-connect-only mode (warning logged). They can reach peers with
public addresses but cannot be reached by other NATed peers.

## 6. Gossip and Anti-Entropy (D4, D5)

### Lifted GossipAdapter (p2p-core)

```java
public class GossipAdapter {
    private final Map<String, EventLog> channelLogs;
    private final TransportProvider transport;      // was: JGroupsTransport
    private final PeerIdentityProvider identityProvider;

    public void gossipEntry(String channelId, EventLogEntry entry) {
        GossipEnvelope envelope = new GossipEnvelope(channelId, entry);
        transport.broadcast(new TransportMessage(
            "GOSSIP_ENVELOPE", envelope.serialize(), entry.agentDid()));
    }

    public void handleIncoming(TransportMessage message) {
        // unchanged — deserialize envelope, append to channel log
    }
}
```

For libp2p, `transport.broadcast()` publishes to the channel's GossipSub
topic. For JGroups, it sends to the JGroups cluster (unchanged behaviour).

### Anti-entropy (unchanged)

Same `AntiEntropyProtocol` from p2p-core. Periodic Merkle root exchange
at the same interval regardless of transport. GossipSub reduces gaps but
does not eliminate them (partitions, late joins). Anti-entropy is the
correctness safety net.

## 7. Standalone Integration

### Builder auto-derivation

`QhorusPeer.Builder.deriveDiscovery()` currently handles JGroups only via
reflection. Extended for libp2p:

```java
private DiscoveryProvider deriveDiscovery(TransportProvider transport) {
    // Try JGroups (existing)
    // Try libp2p
    try {
        Class<?> libp2pTransportClass = Class.forName(
            "io.casehub.qhorus.p2p.libp2p.Libp2pTransport");
        if (libp2pTransportClass.isInstance(transport)) {
            Class<?> libp2pDiscoveryClass = Class.forName(
                "io.casehub.qhorus.p2p.libp2p.Libp2pDiscovery");
            return (DiscoveryProvider) libp2pDiscoveryClass
                .getConstructor(libp2pTransportClass)
                .newInstance(transport);
        }
    } catch (ClassNotFoundException e) { /* not on classpath */ }
    // ...
}
```

### Usage

```java
QhorusPeer peer = QhorusPeer.builder()
    .identity(Ed25519Identity.generate())
    .transport(Libp2pTransport.builder()
        .listenAddress("/ip4/0.0.0.0/tcp/4001")
        .bootstrapPeers("/ip4/relay.example.com/tcp/4001/p2p/QmRelay...")
        .build())
    .build();
```

## 8. Quarkus Integration

### CDI activation

When `casehub.qhorus.p2p.transport=libp2p`, the `p2p-libp2p` module
provides `TransportProvider` and `DiscoveryProvider` beans. The existing
`QhorusPeerProducer` injects them unchanged — it already works with the
SPI interfaces.

The module provides CDI producers gated by `@IfBuildProperty`:

```java
@ApplicationScoped
@IfBuildProperty(name = "casehub.qhorus.p2p.transport", stringValue = "libp2p")
public class Libp2pProducers {

    @Produces @Singleton
    public TransportProvider transport(Libp2pConfig config) { ... }

    @Produces @Singleton
    public DiscoveryProvider discovery(Libp2pTransport transport) { ... }
}
```

## 9. Capability Surface (D7)

The libp2p `Host` is an internal implementation detail of `Libp2pTransport`.
No `host()` accessor is exposed. Consumers interact only through
`TransportProvider` and `DiscoveryProvider`. NAT traversal, Noise
encryption, yamux multiplexing, and DHT are wired internally.

This keeps the libp2p dependency fully encapsulated. If jvm-libp2p proves
unsuitable, the entire module can be replaced without touching any consumer.

## 10. Error Handling

| Scenario | Behaviour |
|----------|-----------|
| All bootstrap peers unreachable | `start()` throws `PeerStartupException` |
| Some bootstrap peers unreachable | Log warning, continue with reachable peers |
| GossipSub message deserialization failure | Silently dropped (same as JGroups) |
| NAT traversal failure | Log warning, direct-connect-only mode |
| Peer disconnects unexpectedly | DHT detects absence, `onPeerLeft` fires |
| Anti-entropy sync response with invalid entries | Entries rejected by `EventLog.append()` validation |

## 11. Testing

### Unit tests (p2p-libp2p)

| Test | Validates |
|------|-----------|
| `Libp2pTransportTest` | SPI contract: start/stop lifecycle, send/broadcast, message handler invocation |
| `Libp2pDiscoveryTest` | SPI contract: start/stop, activePeers, join/leave callbacks |
| `Libp2pGossipSubTest` | Topic subscription on channel join, unsubscription on leave |

### Integration tests (p2p-libp2p)

| Test | Setup | Assertion |
|------|-------|-----------|
| Two-peer gossip | Two in-process libp2p peers, same machine | Entry published by peer A arrives at peer B via GossipSub |
| Anti-entropy sync | Two peers, one with missing entries | Merkle root comparison triggers sync, missing entries transferred |
| Bootstrap discovery | Peer B starts with peer A as bootstrap | Peer B discovers peer A via bootstrap, DHT populates |

### Existing tests (p2p-core, after D4 lift)

The lifted `GossipAdapter` and `AntiEntropyProtocol` are tested with
stub transports in p2p-core — validating transport-independent correctness.
Existing JGroups-specific integration tests in `p2p-jgroups`
(`TwoNodeMeshIntegrationTest`) continue to work against the core versions.

## 12. Maven Coordinates

```xml
<artifactId>casehub-qhorus-p2p-libp2p</artifactId>
<name>CaseHub Qhorus - P2P libp2p Transport</name>
<description>libp2p transport and discovery for internet-wide P2P mesh</description>

<dependencies>
    <dependency>
        <groupId>io.casehub</groupId>
        <artifactId>casehub-qhorus-p2p-core</artifactId>
    </dependency>
    <dependency>
        <groupId>io.libp2p</groupId>
        <artifactId>jvm-libp2p</artifactId>
        <version>1.4.1</version>
    </dependency>
</dependencies>
```

## 13. Constraints and Limitations

- **jvm-libp2p maturity:** Version 1.4.1 has no known production deployments
  (foundation spec D5). Extensive integration testing validates correctness.
  The SPI architecture allows substitution if the library proves unsuitable.
- **No per-channel encryption:** Transport-level Noise encrypts all traffic.
  Per-channel payload encryption (different keys per channel) is out of scope.
- **Bootstrap requirement:** Internet-wide meshes require at least one known
  bootstrap peer address. Zero-config discovery is LAN-only (JGroups mDNS).
- **GossipSub topic overhead:** Each active channel creates a GossipSub topic
  with its own mesh state. Acceptable for typical use (tens to hundreds of
  channels per peer); may need tuning for thousands.

## References

- Foundation spec §6, §9, §12 — `docs/specs/p2p-foundation/2026-12-28-p2p-casehub-foundation-design.md`
- Foundation decisions D1, D5, D11, D13 — `.notes/specs/p2p-foundation/decisions.md`
- `p2p-api/src/main/java/io/casehub/qhorus/p2p/api/transport/TransportProvider.java` — SPI interface
- `p2p-api/src/main/java/io/casehub/qhorus/p2p/api/transport/DiscoveryProvider.java` — SPI interface
- `p2p-jgroups/src/main/java/io/casehub/qhorus/p2p/jgroups/JGroupsTransport.java` — reference implementation
- `p2p-jgroups/src/main/java/io/casehub/qhorus/p2p/jgroups/GossipAdapter.java` — to be lifted to p2p-core
- `p2p-jgroups/src/main/java/io/casehub/qhorus/p2p/jgroups/AntiEntropyProtocol.java` — to be lifted to p2p-core
- `p2p-standalone/src/main/java/io/casehub/qhorus/p2p/standalone/QhorusPeer.java` — standalone builder
- `p2p-quarkus/src/main/java/io/casehub/qhorus/p2p/quarkus/cdi/QhorusPeerProducer.java` — CDI wiring
- `p2p-quarkus/src/main/java/io/casehub/qhorus/p2p/quarkus/config/P2PConfig.java` — config mapping
- jvm-libp2p — https://github.com/libp2p/jvm-libp2p
- GossipSub v1.1 spec — https://github.com/libp2p/specs/blob/master/pubsub/gossipsub/gossipsub-v1.1.md

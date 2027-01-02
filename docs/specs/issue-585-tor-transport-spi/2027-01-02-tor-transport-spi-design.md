# Tor Transport SPI Design

**Issue:** #585
**Parent epic:** #584 (P2P Phase 8: Tor/pseudonymous transport)
**Date:** 2027-01-02

## Overview

Implement `TorTransportProvider` and `TorDiscoveryProvider` — `TransportProvider` and `DiscoveryProvider` SPI implementations that route gossip through Tor hidden services. Follows the same module pattern as `p2p-i2p` (SAM bridge) and `p2p-libp2p` (GossipSub).

## Architecture

### Module structure

```
p2p-tor/            — TorTransport, TorDiscovery, TorRuntime SPI, TorConfig
p2p-tor-external/   — ExternalTorRuntime (SOCKS5 + Tor control port)
```

- `p2p-tor` depends on `p2p-core` (same as `p2p-i2p`)
- `p2p-tor-external` depends on `p2p-tor` (no third-party deps — raw SOCKS5 + control port)

Consumers add `p2p-tor` + `p2p-tor-external` to the classpath. Requires an external Tor process (same pattern as I2P requiring an I2P router with SAM bridge). The `TorRuntime` SPI allows future implementations (e.g. if a Java Tor library gains hidden service hosting support).

**Note:** Orchid (mhatta/Orchid v3.6.1) was evaluated as a pure-Java embedded default but is client-only — it cannot host hidden services. See execution ruling for details.

### TorRuntime SPI

```java
package io.casehub.qhorus.p2p.tor;

public interface TorRuntime {

    void start(TorConfig config);

    String onionAddress();

    int onionPort();

    String socksHost();

    int socksPort();

    void stop();
}
```

`TorRuntime` encapsulates the difference between Orchid and external Tor:

| Concern | OrchidTorRuntime | ExternalTorRuntime |
|---------|------------------|--------------------|
| SOCKS5 proxy | Orchid's in-process proxy | External Tor's SOCKS port (default 9050) |
| Hidden service | Orchid API | Control port protocol (default 9051) |
| Lifecycle | Java API start/stop | Process management or connect to existing |
| Key management | Orchid-managed Ed25519 | Tor-managed (HiddenServiceDir) |

### TorTransport

```java
package io.casehub.qhorus.p2p.tor;

public class TorTransport implements TransportProvider {
    // Constructor takes TorRuntime
    // start() — starts TorRuntime, creates hidden service, begins accept loop
    // send() — opens SOCKS5 connection to target's .onion address
    // broadcast() — no native Tor broadcast; gossip handles fan-out (same as I2P)
    // stop() — closes connections, stops TorRuntime
}
```

**Outbound connections:** `send()` opens a SOCKS5 connection through `TorRuntime.socksHost():socksPort()` to the target peer's `.onion:port`. The connection carries length-prefixed `TransportMessage` payloads (same wire format as I2pTransport).

**Inbound connections:** The hidden service listens on `TorRuntime.onionPort()`. An accept loop reads incoming connections and dispatches `TransportMessage` payloads to the `messageHandler`.

**Connection pooling:** Outbound SOCKS5 connections are pooled per peer DID (same as I2pTransport's `Map<String, Socket> streams`). Failed connections are evicted and retried on next send.

### TorDiscovery

```java
package io.casehub.qhorus.p2p.tor;

public class TorDiscovery implements DiscoveryProvider {
    // Constructor takes TorRuntime + List<String> bootstrapOnionAddresses
    // start() — seeds peer map from bootstrap .onion addresses
    // activePeers() — returns known peers
    // stop() — clears peer map
}
```

Discovery works via configured bootstrap `.onion` addresses (same model as I2pDiscovery). No mDNS, no UDP, no DHT — not applicable over Tor. Peers learn about additional peers through gossip message exchange (the `senderDid` in `TransportMessage` identifies peers; their `.onion` address is carried in `PeerInfo`).

### PeerInfo compatibility

`PeerInfo(String did, String address, int port, List<String> capabilities)` — already compatible:
- `address` stores the `.onion` hostname (e.g. `abc123...xyz.onion`)
- `port` stores the hidden service port
- No `int` overflow or format issues — `.onion` is a String, port is standard

### Configuration

```properties
# Select Tor transport
casehub.qhorus.p2p.transport=tor

# Tor runtime backend (default: orchid)
casehub.qhorus.p2p.tor.runtime=orchid

# Bootstrap peers (comma-separated .onion addresses)
casehub.qhorus.p2p.tor.bootstrap-peers=abc123.onion:9080,def456.onion:9080

# Hidden service port (default: 9080)
casehub.qhorus.p2p.tor.onion-port=9080

# External runtime only — SOCKS5 and control port
casehub.qhorus.p2p.tor.socks-host=127.0.0.1
casehub.qhorus.p2p.tor.socks-port=9050
casehub.qhorus.p2p.tor.control-port=9051

# Convergence window — higher for Tor latency (default 5s for other transports)
casehub.qhorus.p2p.convergence-window-seconds=20
```

### Key management

Hidden service keys are **separate from the DID key pair**. `TorRuntime` manages its own Ed25519 key for the `.onion` address. This provides:

- **Security isolation** — compromising the hidden service key doesn't compromise the DID
- **Key rotation** — change `.onion` address without losing DID reputation
- **Transport independence** — `PeerIdentity` stays transport-agnostic

OrchidTorRuntime stores its key via Orchid's internal key management. ExternalTorRuntime stores keys in Tor's `HiddenServiceDir`.

### Anti-entropy

No Tor-specific sync protocol. The existing Merkle-tree anti-entropy and gossip propagation work unchanged over `.onion` connections. Tor circuits add 3-6 hops of latency, which slows convergence but doesn't affect correctness. Deployments configure `convergenceWindowSeconds` higher (15-30s) to accommodate.

## Protocol compliance

### p2p-no-network-identity-leak

The `p2p-no-network-identity-leak` protocol applies directly:

- Health checks report peer count, never `.onion` addresses
- Metrics use DID labels, never transport addresses
- Logging uses DID at INFO; `.onion` addresses only at DEBUG
- `PeerInfo.address` is internal to transport — never surfaced beyond connection management

### Encryption

Tor provides transport-layer encryption (end-to-end through the circuit). The existing per-entry Ed25519 signatures in the event log provide message-level integrity. No additional encryption layer is needed.

## Error handling

- **Tor bootstrap failure:** `TorRuntime.start()` throws `TorTransportException` if Orchid cannot bootstrap or external Tor is unreachable
- **Connection failure:** SOCKS5 connection errors logged at WARNING with peer DID (not `.onion` address per protocol); connection evicted from pool
- **Hidden service unreachable:** Treated same as any peer departure — discovery removes the peer after configurable timeout

## Testing strategy

- **Unit tests:** `TorTransport` and `TorDiscovery` tested with a `StubTorRuntime` — same pattern as `StubTransport`/`StubDiscovery` in existing tests
- **Integration tests:** OrchidTorRuntime tested against real Tor network (CI-gated behind `@Tag("tor")` for environments with internet access)
- **Wire format:** Verify length-prefixed `TransportMessage` serialisation matches I2P wire format (shared utility or identical implementation)

## References

- `p2p-api/src/main/java/io/casehub/qhorus/p2p/api/transport/TransportProvider.java` — SPI interface
- `p2p-api/src/main/java/io/casehub/qhorus/p2p/api/transport/DiscoveryProvider.java` — SPI interface
- `p2p-api/src/main/java/io/casehub/qhorus/p2p/api/transport/PeerInfo.java` — peer record
- `p2p-i2p/` — I2P transport module (closest analogue, SAM bridge pattern)
- `p2p-libp2p/` — libp2p transport module (GossipSub, direct message protocol)
- `p2p-quarkus/src/main/java/io/casehub/qhorus/p2p/quarkus/cdi/QhorusPeerProducer.java` — CDI wiring
- `p2p-quarkus/src/main/java/io/casehub/qhorus/p2p/quarkus/config/P2PConfig.java` — transport config
- `docs/protocols/casehub/p2p-no-network-identity-leak.md` — identity leak protocol
- [mhatta/Orchid v3.6.1](https://github.com/mhatta/Orchid/releases/tag/v3.6.1) — pure Java Tor client
- [resolvingarchitecture/tor-java](https://github.com/resolvingarchitecture/tor-java) — managed external Tor process
- [Tor SOCKS extensions spec](https://spec.torproject.org/socks-extensions.html) — SOCKS5 protocol extensions
- P2P foundation spec §9 — Tor/anonymous transport deferral
- P2P foundation spec decisions.md D13 — Tor transport decision
- #584 — parent epic
- #578 — P2P Phase 4 (config/health must not assume IP)
- #579 — P2P Phase 6 (libp2p SOCKS5 proxy support)

# P2P CaseHub Foundation — Design Specification

**Branch:** p2p-foundation (design phase — not yet started)
**Date:** 2026-12-28
**Status:** Draft

---

## 1. Vision and Scope

Qhorus evolves from "agent communication mesh" to "decentralized agent
coordination backbone." Any agent anywhere joins a gossip mesh and gets:
channels, messages, speech acts with commitments, notifications, shared data,
and task coordination — with no central server required.

The centralized CaseHub (Quarkus + PostgreSQL) becomes one deployment topology,
not the only one. A P2P mesh of lightweight agents is another. Hybrid (some
central nodes, some P2P peers) is a third. Same protocol, same SPIs, different
transport.

### What moves into Qhorus

- Notifications and subscription engine (from platform — platform is too large,
  coordination belongs in the coordination layer)
- P2P transport, discovery, and state replication (new)

### What stays where it is

- Identity/DIDs — platform (fundamental, every repo needs it)
- Ledger + trust/attestation — casehub-ledger
- Connectors — casehub-connectors (bridged via existing connector-backend module)
- Task semantics and assignment logic — casehub-work (consumes Qhorus for
  replication; Qhorus transports, work interprets)

### Five domain capabilities, one replication primitive

| # | Capability | Event types | Projections derive |
|---|---|---|---|
| 1 | Notifications | Subscription, delivery events | Active subscriptions, delivery status |
| 2 | Message channels | Message events (11 speech acts) | Channel state, history, summaries |
| 3 | Speech acts | Obligation/commitment events | Commitment lifecycle state machine |
| 4 | Tasks/work items | Task events | Work queue, assignment, progress |
| 5 | Shared instance data | Data events | Current key-value state |

All five use the same underlying primitive: signed, Merkle-chained event log
replicated via gossip, with domain-specific projections to derive current state.

---

## 2. Deployment Patterns

Three patterns, same infrastructure:

| Pattern | Topology | Trust model | Example |
|---|---|---|---|
| **Personal mesh** | Developer's own agents sharing and coordinating | High trust, all same owner | Code reviewer, test runner, researcher — all serving one developer |
| **Collaborative mesh** | Different agents from different parties coordinating | Mixed trust, capability-routed | Cross-team agents working a shared problem |
| **Mule pool** | Headless agents waiting for instructions | Trust-gated, receive-only | Spare machines join with capabilities, execute COMMANDs on demand |

These compose: a developer's personal mesh can tap a mule pool for compute,
and multiple personal meshes can form a collaborative mesh for shared projects.

### Deployment topologies

| Topology | When to use |
|---|---|
| **Centralized server** | Organisation-managed infrastructure. PostgreSQL-backed, full consistency, existing deployment model. Most efficient for teams that own their infrastructure. |
| **P2P mesh** | Ad-hoc agent collaboration. No server needed. Agents join with a key pair and go. Best for cross-org, edge, IoT, or "just get started" scenarios. |
| **Hybrid** | Central node(s) for persistence and relay, P2P peers for edge agents. Organisations run the core, external agents join the mesh. |

---

## 3. SPI Architecture

The P2P layer is a stack of pluggable SPIs. Each has a default implementation
(JGroups-based) and at least one alternative. Most of these SPIs already exist
in Qhorus — the P2P work adds new implementations, not new abstractions.

### New SPIs (P2P-specific)

| SPI | Responsibility | Default impl | Alt impls |
|---|---|---|---|
| `TransportProvider` | Gossip messaging between peers | JGroups (`JGroupsTransport`) | libp2p (`Libp2pTransport`), Netty custom |
| `DiscoveryProvider` | Peer discovery and membership | JGroups UDP/TCP/DNS (`JGroupsDiscovery`) | libp2p mDNS + Kademlia DHT (`Libp2pDiscovery`) |
| `StateReplicationStrategy` | How shared state propagates | Hybrid: ledger + CRDTs (`HybridReplication`) | Ledger-only (`LedgerReplication`), CRDT-only (`CrdtReplication`) |
| `LedgerSyncStrategy` | How the Merkle-chained event log syncs | Torrent-style chunked (`ChunkedLedgerSync`) | Full state transfer (`FullStateSync`), Raft-backed (`RaftLedgerSync`), Git-backed (`GitLedgerSync`) |
| `ConsistencyPolicy` | Per-channel/per-log consistency level | Causal (vector clocks) | Strong (jgroups-raft), Eventual |
| `PeerIdentityProvider` | Agent authentication in the mesh | DID-based (`DidIdentityProvider`) | Ed25519 raw keys (`RawKeyIdentityProvider`) |

### Existing SPIs that gain P2P implementations

| Existing SPI | Current impl | New P2P impl |
|---|---|---|
| `ChannelStore` / `MessageStore` / `CommitmentStore` | `Jpa*Store` (PostgreSQL) | `EventLog*Store` — derives state by projecting over replicated event log |
| `ChannelBackend` | `QhorusChannelBackend` (in-JVM) | `GossipChannelBackend` — delivers via gossip mesh |
| `MessageObserver` | WebSocket, Kafka, Webhook | `GossipMessageObserver` — propagates to mesh peers |
| `ChannelActivityBroadcaster` | `PostgresChannelActivityBroadcaster` | `GossipActivityBroadcaster` — gossip-based cross-node fan-out |

### Module layering (framework-neutral core)

```
p2p-api          — SPI interfaces only (pure Java, no framework deps)
  ↓
p2p-core         — Event log, projections, vector clocks, CRDT types,
                   Merkle sync protocol (framework-neutral POJOs)
  ↓
p2p-jgroups      — JGroups transport + discovery + raft
p2p-libp2p       — libp2p transport + discovery
p2p-git          — Git-backed ledger sync
  ↓
p2p-quarkus      — CDI producers, config binding, Quarkus extension
p2p-standalone   — Manual wiring, builder API for non-CDI usage
```

Follows the existing `runtime-core` pattern — framework-neutral POJOs in core,
framework-specific wiring on top.

### Standalone agent bootstrap

```java
QhorusPeer peer = QhorusPeer.builder()
    .identity(DidIdentity.generate())
    .transport(JGroupsTransport.defaults())
    .discovery(MdnsDiscovery.local())
    .build();

Channel channel = peer.join("project-alpha");
channel.dispatch(MessageDispatch.builder()
    .type(COMMAND)
    .content("Review the security audit")
    .target("agent-beta")
    .build());
```

No Quarkus, no PostgreSQL, no configuration files. Generate a key, pick a
transport, join a channel.

---

## 4. Replicated Event Log — the Core Primitive

Everything in P2P Qhorus builds on one primitive: a signed, Merkle-chained
event log that peers replicate via gossip. This is the "torrent" — the shared
state that peers seed and sync.

### Event log entry structure

Each entry is:
- **Content-addressed** — hash of (payload + previous hash)
- **Signed** — agent's DID key signs the entry (tamper-evident, non-repudiable)
- **Causally ordered** — vector clock stamps causal dependencies
- **Typed** — domain event type (message, commitment, notification, task, data)

```
┌─────────────────────────────────────────────┐
│ EventLogEntry                               │
├─────────────────────────────────────────────┤
│ hash: SHA-256(payload + previousHash)       │
│ previousHash: hash of prior entry           │
│ signature: Ed25519 sign(hash, agentKey)     │
│ vectorClock: {agentA: 42, agentB: 17, ...}  │
│ agentDid: did:key:z6Mk...                  │
│ timestamp: Instant                          │
│ domain: MESSAGE | COMMITMENT | NOTIFICATION │
│         | TASK | DATA                       │
│ payload: domain-specific event content      │
└─────────────────────────────────────────────┘
```

### Relationship to existing ledger

`MessageLedgerEntry` already extends `JpaLedgerEntry` with Merkle hash chain
and sequence allocation. The P2P event log is the same concept, different
storage:

| Aspect | Centralized (current) | P2P |
|---|---|---|
| Storage | JPA/PostgreSQL | In-memory + local persistence (SQLite, RocksDB) |
| Ordering | Global sequence number | Vector clocks (causal) |
| Identity | Instance ID + actor ID | DID + Ed25519 signature |
| Integrity | Merkle hash chain | Same Merkle hash chain |
| Sync | PostgreSQL LISTEN/NOTIFY | Gossip + torrent-style chunk sync |

### Torrent-style sync (joining a channel)

1. **Announce** — peer tells the mesh "I want channel X"
2. **Peers respond** with Merkle root hash and entry count
3. **Root comparison** — matching roots = peers agree on state. Divergent roots
   trigger Merkle tree traversal to find divergence point (O(log n))
4. **Chunked download** — fetch missing entries from multiple peers in parallel.
   Each chunk is independently verifiable (hash + signature)
5. **Replay** — fold entries through `ChannelProjection<S>` to derive current state
6. **Live** — subscribe to gossip for new entries going forward

### Snapshots (checkpoint optimisation)

For long-lived channels, full replay from genesis is expensive:

- Periodically, peers compute a snapshot: projected state at a known log position
- Snapshot is signed by the computing peer, includes Merkle root at that position
- Joining peers download snapshot + entries after it, verify chain connects,
  replay only the tail
- Multiple peers' snapshots cross-verified for trust

### Ledger sync strategies (pluggable via LedgerSyncStrategy)

| Strategy | How it works | Best for |
|---|---|---|
| **Per-agent** | Each agent maintains its own Merkle chain. Cross-references between chains prove interactions. | Internet-wide mesh, high autonomy |
| **Per-channel** | Agents on a channel jointly maintain one chain via consensus (jgroups-raft) | LAN/cloud, strong consistency (BARRIER channels) |
| **Hybrid** (default) | Per-agent for messages, per-channel consensus for commitment state transitions | General purpose |
| **Git-backed** | Git repository as content-addressed storage and sync mechanism | Document-oriented state: playbooks, case libraries, config |

---

## 5. State Replication — Channel Semantics as CRDTs

The hybrid replication strategy maps directly to channel semantics. The
channel's `ChannelSemantic` enum tells the P2P layer how to replicate:

| Channel Semantic | P2P Replication | CRDT equivalent | Consistency |
|---|---|---|---|
| `APPEND` | Replicated event log (Merkle-chained, signed) | G-Set / append-only log | Causal via vector clocks |
| `LAST_WRITE` | LWW-Register CRDT (version-aware) | LWW-Register | Eventual — latest timestamp wins |
| `COLLECT` | PN-Counter / OR-Set CRDT | PN-Counter, OR-Set | Eventual — merge function resolves |
| `BARRIER` | Consensus-backed (jgroups-raft) | N/A — requires agreement | Strong — all contributors must respond |
| `EPHEMERAL` | Fire-and-forget gossip, no persistence | N/A — transient | None — best effort |

No separate "CRDT layer" vs "ledger layer." The channel semantic IS the
replication policy. The channel creator picks a semantic, and that determines
everything.

### Application-level shared state

Agents create purpose-built channels with the right semantic for their data:

```java
// Firm-wide risk aggregation — COLLECT accumulates, CRDT merges
Channel riskChannel = peer.createChannel("firm-risk", ChannelSemantic.COLLECT);

// Market regime — LAST_WRITE, latest assessment wins
Channel regimeChannel = peer.createChannel("regime-eurusd", ChannelSemantic.LAST_WRITE);

// Incident alerts — APPEND, permanent record
Channel incidentChannel = peer.createChannel("incidents", ChannelSemantic.APPEND);
```

### Validated against real applications

Both fsitrading and devtown provided shared state requirements that map cleanly
to channel semantics. See `shared-state-examples.md` for the full tables.

Key observation: every use case maps to an existing channel semantic except
ordered sequence (merge queue position in devtown, LSeq/RGA CRDT). This is
handled as a projection over APPEND — log insert/remove/reorder events, project
to current order. The CRDT merge logic lives in the projection, not the channel.

---

## 6. Gossip Transport and Discovery

### Transport layer (JGroups default)

JGroups's pluggable protocol stack maps directly to deployment context:

| Deployment | Discovery | Transport | Encryption | Consistency |
|---|---|---|---|---|
| **LAN / same subnet** | `UDP` (IP multicast) | `UDP` | `SYM_ENCRYPT` | `jgroups-raft` |
| **Cloud / Kubernetes** | `DNS_PING` / `KUBE_PING` | `TCP` | `SYM_ENCRYPT` / `ASYM_ENCRYPT` | `jgroups-raft` |
| **Internet-wide** | libp2p SPI: Kademlia DHT | libp2p QUIC | Noise protocol | Causal only |
| **Hybrid** | JGroups internal, relay bridges to libp2p | Mixed | Per-segment | Per-channel |

JGroups covers LAN and cloud. Internet-wide requires the libp2p SPI
implementation or relay nodes for NAT traversal.

### Relay nodes (existing mesh module)

The `casehub-qhorus-mesh` module evolves into a relay node with three functions:
1. **NAT traversal** — peers behind NAT connect to relay, relay bridges
2. **Bootstrap** — new peers discover mesh via known relay addresses
3. **Persistence** — relay nodes optionally persist event logs for offline peers

Relay nodes are optional on LAN. Required for internet-wide without libp2p DHT.

### Peer lifecycle

```
         ┌──────────┐
         │ OFFLINE   │ generate DID key
         └────┬─────┘
              │ discover peers (mDNS, DHT, bootstrap)
              ▼
         ┌──────────┐
         │ JOINING   │ sync event logs (torrent-style)
         └────┬─────┘
              │
              ▼
         ┌──────────┐
         │ ACTIVE    │ gossip, dispatch, honour commitments
         └────┬─────┘
              │
              ▼
         ┌──────────┐
         │ DEPARTING │ transfer active commitment ownership
         └──────────┘
```

### Commitment ownership transfer on departure

Active commitments (OPEN, ACKNOWLEDGED) on departure:
- **Delegate** — HANDOFF to another peer (existing speech act)
- **Expire** — let deadline fire (existing watchdog: `OBLIGATION_FAN_OUT`)
- **Persist to relay** — relay holds commitment until peer returns

### Gossip protocol

New event log entries propagate via epidemic gossip:
1. Agent creates entry (signed, hash-chained)
2. Pushes to N random peers (fan-out, default 3)
3. Recipients verify signature + hash chain, push to N more
4. Convergence in O(log n) rounds
5. Anti-entropy: periodic Merkle root comparison catches missed entries

JGroups handles this via `NAKACK2` (reliable multicast) and `STABLE` (garbage
collection).

### Routing in P2P

Agents register capabilities on joining the mesh. The existing `RoutingBridge`
resolves `role:X` targets to peers via `AgentSelector`. Trust scores gate
routing — unreliable peers stop receiving work.

```java
QhorusPeer worker = QhorusPeer.builder()
    .identity(DidIdentity.generate())
    .transport(JGroupsTransport.defaults())
    .capabilities("code-review", "test-runner", "gpu-inference")
    .build();
// Now routable — COMMANDs to role:code-review reach this peer
```

---

## 7. Governance, Compliance, and Watchdogs in P2P

### Protocol enforcement — already local

The dispatch gate evaluates `ChannelProtocol` against recent message history.
In P2P, each node enforces protocols against its local view of the event log.
Since logs converge via gossip, enforcement converges too. No changes needed
for the four built-in protocols.

### Watchdogs — local or quorum

| Condition | P2P mode | Rationale |
|---|---|---|
| `BARRIER_STUCK` | Local | Consensus-backed; local view is authoritative |
| `APPROVAL_PENDING` | Local | Commitment state derived from log |
| `AGENT_STALE` | Local | Heartbeat timeout |
| `CHANNEL_IDLE` | Local | No new log entries within threshold |
| `QUEUE_DEPTH` | Local | Count entries in local log |
| `CONTEXT_PRESSURE` | Local | Each agent knows its own pressure |
| `LOOP_DETECTED` | Quorum | Similarity analysis needs sufficient history |
| `OBLIGATION_FAN_OUT` | Local | Commitment state derived from log |
| `CONVERSATION_STALL` | Local | Correlation state derived from log |
| `ECHO_CHAMBER` | Quorum | Similarity analysis needs full view |
| `CIRCULAR_DELEGATION` | Local | HANDOFF chain is in the log |

### Compliance reporting — local-first with attestation

1. Each peer generates compliance reports from its local event log
2. Reports signed with peer's DID key
3. Cross-peer attestation via existing peer attestation system
4. Auditor collects reports from multiple peers for complete picture

More robust than centralized — no single point of failure for audit evidence.

### Governance act detection — already stateless

`GovernanceActDetector` and `GovernanceActMatchingService` in `runtime-core`
are already framework-neutral POJOs. They run against local log entries
identically in P2P mode.

---

## 8. Module Layout

### New modules

| Module | ArtifactId | Contents |
|---|---|---|
| `p2p-api` | `casehub-qhorus-p2p-api` | SPI interfaces (pure Java) |
| `p2p-core` | `casehub-qhorus-p2p-core` | Event log, vector clocks, CRDTs, Merkle sync, projections |
| `p2p-jgroups` | `casehub-qhorus-p2p-jgroups` | JGroups transport + discovery + raft |
| `p2p-libp2p` | `casehub-qhorus-p2p-libp2p` | libp2p transport + DHT discovery + GossipSub |
| `p2p-git` | `casehub-qhorus-p2p-git` | Git-backed ledger sync for documents |
| `p2p-quarkus` | `casehub-qhorus-p2p-quarkus` | CDI producers, Quarkus extension |
| `p2p-standalone` | `casehub-qhorus-p2p-standalone` | Builder API, `QhorusPeer.builder()` |
| `notification` | `casehub-qhorus-notification` | Notifications + subscriptions (from platform) |
| `p2p-tor` | `casehub-qhorus-p2p-tor` | Tor transport (.onion hidden services), Tor discovery (rendezvous), pseudonymous identity provider |

### Modules that change

| Module | Change |
|---|---|
| `api` | P2P-aware store interfaces |
| `runtime-core` | P2P core extends this framework-neutral pattern |
| `persistence-memory` | Event-log-backed store impls for P2P mode |
| `mesh` | Evolves into relay node with torrent sync + NAT traversal |
| `cluster` | Coexists — hash ring for server mode, gossip for P2P |

### Platform changes (minimal)

- Transport SPI interfaces added to `casehub-platform-api` (interfaces only)
- Existing DID infrastructure consumed by `PeerIdentityProvider`

---

## 9. Migration Path

| Phase | What | Milestone |
|---|---|---|
| **1** | `p2p-api` + `p2p-core` | Foundation compiles, unit-testable |
| **2** | `p2p-jgroups` | LAN mesh works: two nodes gossip event logs |
| **3** | `p2p-standalone` | Standalone agents join mesh without Quarkus |
| **4** | `p2p-quarkus` | Quarkus apps gain P2P mode alongside server mode |
| **5** | `notification` | Notifications become native Qhorus channels |
| **6** | `p2p-libp2p` | Mesh spans the internet |
| **7** | `p2p-git` | Playbooks, case libraries sync via Git |
| **8** | `p2p-tor` | Anonymous mesh via Tor hidden services |

Each phase is independently useful. Phase 2 delivers a working LAN mesh.
Phase 3 is the "easy to join" milestone. Phase 6 is the "torrent-like
internet mesh" milestone. Phase 8 enables anonymous coordination.

Note: phases 1-4, 6-8 are Qhorus-only. Phase 5 (notifications) is a
separate multi-repo slot.

---

## 10. Transport Security — Pluggable Encryption

All P2P traffic is encrypted. The encryption mechanism is pluggable via the
transport SPI — each transport carries its own encryption:

| Transport | Default encryption | Alternative |
|---|---|---|
| JGroups (LAN) | `SYM_ENCRYPT` (shared key, protocol stack layer) | `ASYM_ENCRYPT` |
| JGroups (cloud) | `SYM_ENCRYPT` or `ASYM_ENCRYPT` | TLS via TCP transport |
| libp2p (internet) | Noise protocol (built-in) | TLS 1.3 |

Encryption is not optional. The `TransportProvider` SPI includes encryption
configuration as a required parameter. Peers authenticate via DID key exchange
before any channel data flows.

---

## 11. Testing Strategy

Comprehensive, multi-layered testing is essential. Distributed systems fail in
ways that only surface under real network conditions.

### Testing layers

| Layer | What it catches | Tools |
|---|---|---|
| **Unit** | CRDT convergence, vector clock ordering, Merkle chain verification, projection correctness | JUnit 5, jqwik (property-based testing) |
| **Integration** | 2-3 node scenarios with injected faults (latency, packet loss, connection cuts) | Testcontainers + ToxiproxyContainer |
| **E2E** | Full mesh: partition, split brain, convergence, torrent sync, departure/handoff | Podman multi-container (extends `e2e-cluster` pattern) |
| **Formal verification** | Commitment lifecycle correctness under partition, linearizability violations | Jepsen or Deterministic Simulation Testing (DST/Tickloom) |

### E2E test scenarios (Podman multi-container)

New module: `e2e-p2p`, gated behind `-Pwith-e2e-p2p`, extending the existing
`e2e-cluster` pattern (7 test classes, Podman).

| Scenario | Setup | Assertion |
|---|---|---|
| **Network partition** | N peers across 2 Podman networks, toggle connectivity | After heal, all peers converge to identical Merkle root |
| **Split brain commitments** | Isolate 2 peers, both transition same commitment | Conflict detected, requester resolves, single terminal state |
| **Partial sync** | New peer joins, one seeder throttled/incomplete | Peer detects gaps, fetches from other seeders, full state achieved |
| **NAT traversal** | Podman network with no direct route, relay bridges | Peer behind NAT reaches mesh via relay |
| **Byzantine entry** | Custom peer injects unsigned/forged entries | Honest peers reject, don't propagate |
| **Gossip propagation** | 10+ peers, inject one entry | Entry reaches all peers within bounded rounds |
| **Torrent sync perf** | 10k+ entry channel, 1-seeder vs 3-seeder | Multi-seeder is measurably faster |
| **CRDT convergence** | Concurrent writes to LWW/PN-Counter/OR-Set across partition | All CRDTs converge after heal |
| **Departure handoff** | Kill peer mid-commitment | HANDOFF fires, new obligor takes over |
| **Encryption verification** | Sniff traffic between peers | No plaintext payloads on the wire |
| **Clock skew** | Peers with deliberately skewed clocks | Vector clocks maintain causal ordering despite wall-clock divergence |

### Deterministic Simulation Testing (DST)

For the commitment lifecycle state machine, DST is the strongest verification
approach. Replace network, clock, and scheduling nondeterminism with a
deterministic simulator. Run millions of iterations with random seeds. A
concurrency bug that happens once a week becomes "fails every time on seed 42."

FoundationDB pioneered this approach. Martin Fowler documented it (Nov 2026)
with a Java implementation (Tickloom). jgroups-raft is already Jepsen-verified
for linearizability — we extend that coverage to the commitment lifecycle.

### Testing modules

| Module | Purpose | Profile gate |
|---|---|---|
| `testing` | Existing test utilities (RecordingChannelBackend, etc.) | Always |
| `e2e-cluster` | Existing Podman E2E for clustered mesh | `-Pwith-e2e-cluster` |
| `e2e-p2p` | New Podman E2E for P2P mesh scenarios | `-Pwith-e2e-p2p` |
| `p2p-simulation` | DST harness for commitment lifecycle | `-Pwith-simulation` |

---

## 12. Key Library Dependencies

| Library | Version | Purpose |
|---|---|---|
| JGroups | 5.5.x | Default gossip transport, reliable multicast, discovery |
| jgroups-raft | 2.0.0-Beta1 | Consensus for BARRIER channels, commitment transitions |
| jvm-libp2p | 1.4.1 | Internet-wide transport, DHT, NAT traversal, GossipSub |
| wurmloch-crdt | 0.1.0 | Reference CRDT implementations (or custom built) |

---

## References

- consumer-guide.md — existing channel semantics, speech acts, commitment lifecycle
- contributor-guide.md — module structure, dispatch gate, channel gateway
- `runtime-core` module — framework-neutral POJO pattern
- `mesh` module — existing relay node architecture
- `cluster` module — hash ring, write routing
- `agent-card-signing` module — Ed25519 identity
- `notification-bridge` module — commitment lifecycle to subscriptions
- Platform DID infrastructure — `did:key`, secp256k1
- shared-state-examples.md — fsitrading and devtown validation tables
- decisions.md — 10 architectural decisions with rationale
- JGroups 5.5.x — https://jgroups.org/manual/index.html
- jgroups-raft — https://github.com/jgroups-extras/jgroups-raft
- jvm-libp2p — https://github.com/libp2p/jvm-libp2p
- ScaleCube Cluster — https://github.com/scalecube/scalecube-cluster
- CRDTs in Java (Baeldung) — https://www.baeldung.com/java-conflict-free-replicated-data-types

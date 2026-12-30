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
| 2 | Message channels | Message events (10 speech acts) | Channel state, history, summaries |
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

### Tenancy model for P2P mode

The existing server-mode tenancy model (every entity has a `tenancyId`,
all queries are scoped by `tenancyId`) does not apply to P2P mode.
In P2P mode, **a mesh is a tenant** — all peers in a mesh share one
operational context, and isolation is at the mesh boundary:

| Scenario | Tenancy | Isolation mechanism |
|---|---|---|
| Personal mesh | Single implicit tenant | Physical: all peers belong to one operator |
| Collaborative mesh | Single implicit tenant per mesh | Mesh join requires peer-to-peer trust (DID + capability gate) |
| Mule pool | Single implicit tenant | Mule peers accept work only from trusted requester DIDs |
| Hybrid (central + P2P peers) | The central node's tenant context applies to its mesh | Relay node enforces tenant boundary — P2P peers joining via relay inherit the relay's tenancy |

**Multi-tenant isolation in P2P mode is achieved by running separate meshes
per tenant, not by scoping within a single mesh.** A single gossip mesh
does not support multiple isolated tenants — there is no tenant gate in the
gossip protocol. Organisations that need multi-tenant P2P isolation must run
one mesh per tenant (each with its own bootstrap/relay) or use server mode.

**Existing store compatibility:** The P2P `EventLog*Store` implementations
provide a tenancy adapter for hybrid topology integration. When a P2P peer's
event log entries are bridged to a server-mode central node, the bridge
applies the relay's tenancy context. P2P-native deployments have no
`tenancyId` in event log entries — this is intentional; tenancy is at the
mesh level.

### New SPIs (P2P-specific)

| SPI | Responsibility | Default impl | Alt impls |
|---|---|---|---|
| `TransportProvider` | Gossip messaging between peers | JGroups (`JGroupsTransport`) | libp2p (`Libp2pTransport`), Netty custom |
| `DiscoveryProvider` | Peer discovery and membership | JGroups UDP/TCP/DNS (`JGroupsDiscovery`) | libp2p mDNS + Kademlia DHT (`Libp2pDiscovery`) |
| `StateReplicationStrategy` | How shared state propagates | Hybrid: ledger + CRDTs (`HybridReplication`) | Ledger-only (`LedgerReplication`), CRDT-only (`CrdtReplication`) |
| `LedgerSyncStrategy` | How the Merkle-chained event log syncs | Torrent-style chunked (`ChunkedLedgerSync`) | Full state transfer (`FullStateSync`), Raft-backed (`RaftLedgerSync`) |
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
    .discovery(JGroupsDiscovery.mdns())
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
- **Content-addressed** — hash of ALL integrity-critical fields
- **Signed** — agent's DID key signs the hash (tamper-evident, non-repudiable)
- **Causally ordered** — vector clock stamps causal dependencies
- **Typed** — domain event type (message, commitment, notification, task, data)

```
┌─────────────────────────────────────────────┐
│ EventLogEntry                               │
├─────────────────────────────────────────────┤
│ hash: SHA-256(agentDid + vectorClock +      │
│       timestamp + domain + eventType +      │
│       payload + previousHash)               │
│ previousHash: hash of prior entry (per-     │
│              agent chain, null at genesis)  │
│ signature: Ed25519 sign(hash, agentKey)     │
│ vectorClock: {agentA: 42, agentB: 17, ...}  │
│ agentDid: did:key:z6Mk...                  │
│ timestamp: HLC (Hybrid Logical Clock)       │
│ domain: MESSAGE | COMMITMENT | NOTIFICATION │
│         | TASK | DATA | METADATA            │
│ eventType: for MESSAGE domain:              │
│   QUERY | COMMAND | RESPONSE | STATUS |     │
│   DECLINE | HANDOFF | DONE | FAILURE |      │
│   PROPOSE | EVENT                           │
│            (other domains: domain-specific) │
│ payload: domain-specific event content      │
└─────────────────────────────────────────────┘
```

**HLC (Hybrid Logical Clock):** Each entry's `timestamp` is an HLC — a tuple
`(physicalMs, logicalCounter)` that advances monotonically and respects causality.
On send: `hlc = max(localHlc, now_ms) + 1 logical tick`. On receive: advance
local HLC past the received HLC before writing the next entry. HLC stays within
NTP error bounds of wall time (typically ≤ 250ms) while guaranteeing that
causally-related entries are always ordered correctly even under clock skew.
`LAST_WRITE` uses HLC comparison for "latest wins" — not raw `Instant`.

### Merkle chain vs vector clock — complementary, not redundant

Each entry carries both a Merkle hash chain and a vector clock. These serve
distinct purposes and are not interchangeable:

| Mechanism | Scope | Purpose | Used in |
|---|---|---|---|
| **Merkle hash chain** (`previousHash`) | Per-agent | Tamper-evident ordering within a single agent's history. Each agent's entries form an immutable chain verifiable by anyone with the agent's DID key. | Sync protocol (Merkle tree comparison to find divergence), snapshot verification, byzantine entry rejection |
| **Vector clock** | Cross-agent | Causal ordering across agents. Records which entries from other agents a given entry has causally observed. | APPEND projection ordering, anti-entropy, detecting concurrent updates for CRDT merge |

**Sync protocol:** Merkle trees are built over the per-agent hash chain order.
During torrent-style sync, peers exchange Merkle roots per agent chain and
traverse to find divergence. The vector clock is not used for sync efficiency
— it is used by the projection to merge entries from multiple agents into a
causally-consistent view after they are downloaded.

**APPEND channels:** The projection merges entries from multiple agent chains
using vector clock order (causal). The Merkle chain guarantees each agent's
entries arrived intact; the vector clock establishes their cross-agent
ordering.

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
2. **Peers respond** with per-agent Merkle root hashes and entry counts. Each
   agent that has written to the channel has its own Merkle chain; peers report
   a root hash per agent chain (e.g., `{agentA: root_abc, agentB: root_def}`).
3. **Per-agent root comparison** — for each agent chain, compare roots across
   responding peers. Matching roots = peers agree on that agent's history.
   Divergent roots trigger Merkle tree traversal on the divergent chain to find
   the divergence point (O(log n) per divergent chain). Complexity scales with
   the number of agents who have written to the channel, not entry count.
4. **Chunked download** — fetch missing entries from multiple peers in parallel.
   Each chunk is independently verifiable (hash + signature per entry)
5. **Replay** — fold entries from all agent chains through `ChannelProjection<S>`,
   ordered by vector clock, to derive current state
6. **Live** — subscribe to gossip for new entries going forward

### Snapshots (checkpoint optimisation)

For long-lived channels, full replay from genesis is expensive:

- Periodically, peers compute a snapshot: projected state at a known log position
- Snapshot is signed by the computing peer, includes per-agent Merkle roots at
  that position plus the vector clock frontier (each agent's latest sequence)
- Joining peers download snapshot + entries after it, verify chain connects,
  replay only the tail

**Snapshot cross-verification protocol:**

A joining peer requests snapshots from multiple peers and verifies them:

1. **Merkle root comparison:** Snapshots at the same log position from different
   peers must have identical per-agent Merkle roots. If roots match, the
   projected state is trusted (the inputs were identical, and the projection is
   deterministic). If roots diverge, the peer falls back to full replay for the
   divergent agent chains.

2. **Minimum attestation:** A snapshot is trusted when at least 2 independent
   peers (configurable via `snapshot.min-attestors`, default 2) produce
   snapshots with matching Merkle roots at the same position. Single-peer
   snapshots are accepted only in personal meshes (high trust) or when no other
   peers are available (with a warning logged).

3. **Byzantine defence:** A byzantine peer can forge a snapshot with valid
   Merkle roots but corrupted projected state only if it also forges the
   underlying Merkle chains — which would be detectable during tail replay
   (the tail entries' hashes won't connect to the snapshot's Merkle roots).
   Snapshot-only corruption without chain forgery is impossible because the
   projection is deterministic: same inputs → same output. If the Merkle roots
   match between the byzantine peer and an honest peer, the projected state
   must also match.

4. **Fallback:** If snapshot verification fails (too few attestors, root
   mismatch, chain discontinuity), the peer falls back to full replay from
   genesis. This is slow but always correct.

### Channel creation and discovery in P2P mode

In server mode, `ChannelService.findOrCreateByName()` uses a DB unique
constraint on channel name + tenancyId for concurrent create serialization.
In P2P mode, there is no database. Channels are created and discovered via
the event log itself.

**Channel registry:** Every mesh has a well-known **mesh control log** — a
special APPEND event log that all peers replicate. This control log records
mesh-wide metadata events including channel creation, channel configuration
changes, and peer membership announcements.

**Channel creation protocol:**

1. `peer.createChannel("project-alpha", APPEND)` posts a `CHANNEL_CREATED`
   event to the mesh control log, containing: channel name, channel semantic,
   creator DID, creation HLC timestamp, and a unique channel ID (UUID).
2. The event propagates via gossip. All peers that receive it begin accepting
   entries for that channel ID.

**Concurrent create resolution:** If two peers simultaneously create a channel
with the same name but different semantics, two `CHANNEL_CREATED` events exist
in the control log with no causal ordering (concurrent). Resolution rule:
**first-wins by HLC** — the event with the lower HLC timestamp is authoritative.
The channel adopts that event's semantic and channel ID. The losing event is
ignored (the channel already exists). This is safe because no domain entries
can exist for the channel yet — the winning `CHANNEL_CREATED` event must be
gossiped to a peer before that peer can post entries to the channel.

If both create events have the same semantic, the concurrent create is
harmless — both are functionally equivalent. The lower-HLC-timestamp event
is canonical for the channel ID.

**Channel discovery (`peer.join`):** `peer.join("project-alpha")` queries the
local control log projection for a channel with that name. If found, the peer
begins torrent-style sync for that channel's event log. If not found, the peer
waits for gossip to deliver a matching `CHANNEL_CREATED` event (with a
configurable timeout).

**EventLogEntry domain:** The `CHANNEL_CREATED` event uses a new domain value
in the mesh control log. The five-domain taxonomy (MESSAGE, COMMITMENT,
NOTIFICATION, TASK, DATA) applies to channel-scoped event logs. The mesh
control log uses METADATA as its domain — a sixth domain value that exists
only in the control log and is not used in channel-scoped logs.

### Ledger sync strategies (pluggable via LedgerSyncStrategy)

| Strategy | How it works | Best for |
|---|---|---|
| **Per-agent** | Each agent maintains its own Merkle chain. Cross-references between chains prove interactions. | Internet-wide mesh, high autonomy |
| **Per-channel** | Agents on a channel jointly maintain one chain via consensus (jgroups-raft) | LAN/cloud, strong consistency (BARRIER channels) |
| **Hybrid** (default) | Per-agent for messages, per-channel consensus for commitment state transitions | General purpose |
| ~~**Git-backed**~~ | ~~Git repository as content-addressed storage and sync mechanism~~ | **Reclassified in Phase 7 spec** — Git is a `LocalStore` for replicated collections (`GitStore`), not a `LedgerSyncStrategy`. See `2026-12-30-replicated-shared-state-design.md` §5. The three design questions (remote discovery, concurrent push, remote hosting) are resolved there for the `LocalStore` role. A Git-backed `LedgerSyncStrategy` for the event log itself is deferred — no compelling use case identified. |

---

## 5. State Replication — Channel Semantics as CRDTs

The hybrid replication strategy maps directly to channel semantics. The
channel's `ChannelSemantic` enum tells the P2P layer how to replicate:

| Channel Semantic | P2P Replication | CRDT equivalent | Consistency |
|---|---|---|---|
| `APPEND` | Replicated event log (Merkle-chained, signed) | G-Set / append-only log | Causal via vector clocks |
| `LAST_WRITE` | LWW-Register CRDT (HLC-ordered) | LWW-Register | Eventual — latest HLC wins |
| `COLLECT` | PN-Counter / OR-Set CRDT | PN-Counter, OR-Set | Eventual — merge function resolves |
| `BARRIER` | Threshold-vote: all required contributors must sign a completion entry | N/A — requires agreement | Strong — all declared contributors must respond |
| `EPHEMERAL` | Fire-and-forget gossip, no persistence | N/A — transient | None — best effort |

No separate "CRDT layer" vs "ledger layer." The channel semantic IS the
replication policy. The channel creator picks a semantic, and that determines
everything.

### BARRIER consensus in P2P mode

BARRIER does not use Raft consensus for contributor agreement. It uses
**threshold-vote consensus**: each required contributor posts a signed
completion entry to the event log. The BARRIER resolves when all declared
contributors' completion entries are present in the converged log. This
tolerates dynamic contributor sets because contributors are identified by
their DID, not by Raft group membership.

Raft (via `jgroups-raft`) is used only for the `RaftLedgerSync` strategy
(per-channel consensus on the event log itself) — not for BARRIER completion.
This keeps Raft confined to nodes that need LAN-grade strong log ordering, and
makes BARRIER work in internet-wide meshes where dynamic Raft membership would
be intractable. The existing `BARRIER_STUCK` watchdog fires when contributors
fail to post completion entries within the deadline threshold.

BARRIER in P2P mode has one explicit constraint: the contributor set is
resolved at barrier-creation time. Role-based contributors (`role:analyst`)
are resolved to current instances at channel creation. New peers joining with
that role after creation are advisory participants, not required contributors.
This matches how the existing server-mode implementation locks the
`barrierContributors` list at channel instantiation.

### Commitment conflict resolution in P2P mode

In server mode, `CommitmentService` uses `@Transactional` database operations
to serialize concurrent terminal transitions — the DB ensures only one terminal
state wins. In P2P mode, concurrent terminal events can exist in the event log
(e.g., DONE and EXPIRED posted during a network partition).

**Deterministic conflict resolution rule:** When the commitment projection
encounters multiple terminal events for the same commitment, they are resolved
by type-based precedence:

```
FULFILLED > DECLINED > FAILED > DELEGATED > EXPIRED
```

Rationale: evidence of work (FULFILLED) always beats a timeout (EXPIRED).
An explicit refusal (DECLINED) beats a timeout. An attempted-but-failed
resolution (FAILED) beats a timeout. A delegation (DELEGATED) beats a timeout
because a child commitment was created. EXPIRED is the lowest-priority terminal
state because it carries no evidence of agent action — it is a deadline lapse.

This means: if the obligor completes the work and posts DONE during a partition,
but the requester's side fires OBLIGATION_FAN_OUT and posts EXPIRED, the
commitment resolves as FULFILLED after partition healing. The obligor's work
is not silently discarded.

**Expiry semantics in P2P mode:** EXPIRED is a **log event**, not a local
projection. The peer whose `OBLIGATION_FAN_OUT` watchdog fires posts an
EXPIRED event entry to the event log, signed with that peer's DID. This
makes the expiry auditable and tamper-evident (unlike a local-only projection
that leaves no trace).

**Duplicate expiry prevention:** Multiple peers may independently detect
the same overdue commitment and each post EXPIRED entries. This is harmless:
the projection applies the same conflict resolution rule regardless of how
many EXPIRED entries exist. The first EXPIRED entry observed is authoritative;
duplicates are idempotent. No coordination is needed to prevent duplicate
posts — the event log tolerates them by design.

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
to current order.

The correct framing: LSeq/RGA convergence is **not** a merge function in the
projection — it is a unique position identifier encoded in each INSERT event
payload. When agent A inserts item X at position `p1` and agent B concurrently
inserts item Y at position `p2`, both INSERT events are logged with their LSeq
unique IDs. The projection replays all INSERT events using their LSeq IDs to
determine canonical order — this is deterministic regardless of event arrival
order. No merge function is needed at projection time; the ordering is fully
determined by the payload encoding. This is the correct LSeq semantics and
the reason it works over an APPEND log.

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
         ┌──────────┐◄──────────────────────────────┐
         │ ACTIVE    │ gossip, dispatch, honour       │ reconnect
         └────┬─────┘ commitments                   │ during grace
              │ graceful departure                   │ period
              ▼                                      │
         ┌──────────┐                                │
         │ DEPARTING │ transfer active commitments ───┘
         └────┬─────┘
              │ commitment transfer complete (or deadline elapsed)
              ▼
         ┌──────────┐
         │ OFFLINE   │
         └──────────┘
```

Transitions:
- `ACTIVE → DEPARTING`: peer initiates graceful shutdown; broadcasts departure announcement to mesh
- `DEPARTING → OFFLINE`: when all active commitments are transferred, delegated, or expired; or when the departure grace period (configurable, default 30s) elapses
- `DEPARTING → ACTIVE`: peer reconnects within the grace period; cancels departure; resumes normal operation. In-flight commitment transfers that have already been accepted by another peer are finalized; transfers not yet accepted are rolled back.
- `DEPARTING → OFFLINE` (crash path): detected by other peers via heartbeat timeout; no departure announcement. Peers apply the default departure policy to that peer's open commitments.

### Commitment ownership transfer on departure

**Decision authority:** The departing peer itself decides the transfer strategy
for each open commitment before it transitions to DEPARTING. If it crashes
(heartbeat timeout, no departure announcement), other peers apply the default
policy.

| Initiator | Strategy | When |
|---|---|---|
| Departing peer (graceful) | HANDOFF to another capable peer | Peer has time to coordinate — preferred path |
| Departing peer (graceful) | Persist to relay | Relay available, peer may return within timeout |
| Departing peer (graceful) | Allow deadline expiry | Commitment deadline imminent; expiry is correct outcome |
| Other peers (crash detected) | Allow deadline expiry via `OBLIGATION_FAN_OUT` watchdog | Default policy on crash |

**Relay unavailability:** If no relay is available and the peer crashes with
open commitments, the commitments remain in the gossip-replicated event log
(as long as at least one other peer has them). The `OBLIGATION_FAN_OUT`
watchdog fires on any peer that observes the commitment past its deadline,
triggering the standard expiry path. If the crashing peer was the only holder
of the event log segment containing the commitment, that commitment is lost.
This is an acknowledged limitation of a P2P mesh with no relay — the relay
exists precisely to prevent this.

**Partial execution:** A HANDOFF carries in-progress context in its content
field. The spec does not define a standard schema for in-progress work state
because work state is application-specific. Applications that need in-flight
work transfer must include progress context in their HANDOFF content. This is
already the convention for HANDOFF in server mode.

**Acknowledgement:** A commitment transfer is complete when the new obligor
posts an ACKNOWLEDGED entry to the event log (picked up by gossip). Until
then, the departing peer retains responsibility.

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
resolves `role:X` targets to peers via `AgentSelector`.

**Trust-gated routing by topology:**

| Topology | Trust scoring | Mechanism |
|---|---|---|
| **Server mode** | Yes — `DefaultObligorTrustPolicy` delegates to `TrustGateService` (casehub-ledger) | `minObligorTrust` config threshold checked against ledger trust scores |
| **Hybrid** | Yes — via central node's casehub-ledger; relay bridges trust scores to P2P peers as `LAST_WRITE` channel per agent | P2P peers cache trust scores from the relay-replicated trust channel |
| **Pure P2P** | No — `ObligorTrustPolicy` defaults to permit-all (`minObligorTrust = 0.0`) | Routing is capability-matched only; casehub-ledger is not on the P2P classpath |

In pure P2P mode, `DefaultObligorTrustPolicy` is not instantiated (it requires
`TrustGateService` from casehub-ledger, which is not a P2P dependency). The
`p2p-standalone` module provides a `PermitAllObligorTrustPolicy` as the default
`ObligorTrustPolicy` SPI implementation. This is equivalent to
`minObligorTrust = 0.0` — all COMMAND dispatch is permitted regardless of
obligor trust score.

P2P-native trust scoring (without casehub-ledger) is a future capability.
The projection already derives commitment outcomes from the event log;
computing trust scores from those outcomes is a natural extension but is not
in scope for the foundation spec.

```java
QhorusPeer worker = QhorusPeer.builder()
    .identity(DidIdentity.generate())
    .transport(JGroupsTransport.defaults())
    .capabilities("code-review", "test-runner", "gpu-inference")
    .build();
// Now routable — COMMANDs to role:code-review reach this peer
```

**Capability vocabulary in P2P mode:** ADR-0003 (capability-vocabulary-as-validated-value-type)
and ADR-0004 (capability-validation-mode-as-deployment-config) apply with the
following P2P adjustment:

| Validation mode | P2P behaviour |
|---|---|
| `STRICT` | Not recommended for open meshes — rejects peers with unknown capabilities and fragments the mesh. Use only in closed deployments. |
| `WARN` | Default for collaborative and mule-pool meshes — unknown capabilities are logged but accepted. |
| `NONE` | Default for personal meshes and internet-wide open meshes — no vocabulary enforced. |

The vocabulary authority in P2P mode is the local node's configuration — there
is no central vocabulary server. Hybrid topology: the central node's vocabulary
configuration applies to its managed mesh segment.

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

### Watchdog quorum definition for gossip mesh

For `LOOP_DETECTED` and `ECHO_CHAMBER`, "quorum" is defined as:

> A peer evaluates the watchdog when its local event log contains entries
> from at least **N distinct peers** within the analysis window (configurable;
> default N=3). The watchdog runs when this threshold is met, not when the
> full mesh has converged.

This is a **soft quorum** — the watchdog is advisory. Under gossip lag, a peer
may evaluate with an incomplete view and produce a false negative (miss a loop
or echo that would be visible with full convergence). This is acceptable:
advisory watchdogs fire when they can fire. False negatives are preferable to
blocking dispatch while waiting for log convergence.

The analysis window (time range of entries to consider) is bounded and
configurable per watchdog instance. Peers that join after the window opens are
not counted toward the quorum threshold.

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
| `p2p-git` | `casehub-qhorus-p2p-git` | `GitStore` — filesystem-git `LocalStore` for replicated collections (Phase 7 spec: `2026-12-30-replicated-shared-state-design.md`) |
| `p2p-quarkus` | `casehub-qhorus-p2p-quarkus` | CDI producers, Quarkus extension |
| `p2p-standalone` | `casehub-qhorus-p2p-standalone` | Builder API, `QhorusPeer.builder()` |
| `notification` | `casehub-qhorus-notification` | Notifications + subscriptions (from platform) — Phase 5 is a separate multi-repo slot; scope, migration path, and notification-bridge deprecation are defined in that slot's spec |

### Modules that change

| Module | Change |
|---|---|
| `api` | P2P-aware store interfaces |
| `runtime-core` | P2P core extends this framework-neutral pattern |
| `persistence-memory` | Event-log-backed store impls for P2P mode |
| `mesh` | Evolves into relay node with torrent sync + NAT traversal |
| `cluster` | Unchanged — hash ring, DB locks, heartbeat for server mode only (see below) |

### Cluster module activation boundary

The `cluster` module and the P2P modules are **mutually exclusive on a single
node**. They serve different topologies and do not coexist in the same JVM:

| Activation | Config gate | Consistency floor | Storage |
|---|---|---|---|
| **Server mode** | `casehub.qhorus.relay.enabled=true` (`@IfBuildProperty`) | DB-level `SELECT FOR UPDATE` + hash ring | PostgreSQL |
| **P2P mode** | `casehub.qhorus.p2p.enabled=true` | Vector clocks + threshold-vote for BARRIER | Gossip-replicated event log (SQLite/RocksDB) |

A node runs in exactly one mode. In a **hybrid topology**, central nodes run
server mode and P2P peers run P2P mode — they are separate processes.
Communication between the two happens via the relay node (which bridges the
gossip mesh to the server-mode PostgreSQL-backed channels) — the relay is the
boundary, not a mixed-mode node.

**SPI boundary:** `ConsistencyPolicy` and `StateReplicationStrategy` govern
P2P channels. `ClusterManager.canServeWrites()` and `quorumEnforced` govern
server-mode channels. These operate in separate activation paths and cannot
collide. Neither mode's SPIs are active in the other mode.

**D1–D47 (distributed-mesh decisions):** All 47 decisions remain valid for
server mode. The P2P spec does not supersede any of them. D4 (eventual
consistency + total order per channel), D11 (hybrid hash ring + DB locks),
D47 (quorum enforcement) all continue to govern server-mode deployments
unchanged.

**Hybrid topology consistency boundary:** A COMMAND dispatched on the server-mode
central node and a COMMAND dispatched on a P2P peer are correlated via their
`correlationId` — the same speech act semantics apply. The relay node bridges
event log entries from P2P peers into server-mode commitment records (and vice
versa) via a bridge adapter. The consistency model for each is independent:
server-mode commitments use PostgreSQL transactions; P2P commitments use the
event log. Cross-boundary correlation is possible; cross-boundary transaction
atomicity is not. This is an explicit constraint of hybrid topology.

### Relay bridge adapter (hybrid topology)

The relay bridge adapter is the component that translates between P2P event log
entries and server-mode JPA records. It lives in the `mesh` module (which
evolves into the relay node per §6) because the relay is the topology boundary.

**Module:** `casehub-qhorus-mesh` (existing). The bridge adapter is a new
component within the existing relay module — not a separate module. It depends
on both `p2p-core` (for `EventLogEntry`) and `runtime-core` (for the existing
store SPIs).

**Interface — P2P to server direction:**

When a P2P peer posts an event log entry that the relay receives via gossip:
1. The relay validates the entry (signature, hash chain, vector clock)
2. The bridge adapter maps `EventLogEntry` fields to server-mode records:
   - `EventLogEntry.payload` (MESSAGE domain) → `Message` JPA entity
   - `EventLogEntry.payload` (COMMITMENT domain) → `Commitment` state transition
   - `EventLogEntry.agentDid` → resolved to an `instanceId` via the relay's
     DID-to-instance mapping (maintained at peer join time)
   - `EventLogEntry.timestamp` (HLC) → `Instant` (the physical component)
3. Server-mode records are persisted to PostgreSQL via the existing store SPIs
4. The relay's `tenancyId` is applied to all bridged records (§3 tenancy model)

**Interface — server to P2P direction:**

When a server-mode message or commitment transition occurs on the central node:
1. The bridge adapter creates an `EventLogEntry` signed with the **relay's own
   DID** — not the original actor's DID. The relay is a trusted intermediary in
   hybrid topology; it signs entries on behalf of server-mode actors.
2. The entry's `payload` encodes the original actor's identity so P2P peers
   can attribute the action correctly
3. The entry is injected into the gossip mesh via the relay's transport

**Trust model:** The relay is a trusted third party in hybrid topology. This is
an explicit and intentional constraint: hybrid topology trades pure P2P trust
(every entry signed by its author) for interoperability with server mode
(the relay vouches for server-mode actors). P2P peers that cannot accept
relay-signed entries should use pure P2P topology instead.

**Consistency guarantees:** The bridge is eventually consistent in both
directions. P2P → server: the relay processes event log entries as they arrive
via gossip; there is no transaction boundary spanning the gossip receive and
the PostgreSQL write. Server → P2P: server-mode transitions are observed via
`MessageObserver` and bridged to event log entries asynchronously. The bridge
does not provide cross-boundary atomicity (confirmed in §8 cluster activation
boundary).

**Relay-signed entries and obligor identity validation:** The commitment
projection must handle entries where `agentDid` is a relay DID, not the
original actor. The projection uses a **relay-aware identity resolution**
strategy:

When the projection encounters an event from a known relay DID, it extracts
`payload.originalActorId` for obligor validation instead of using `agentDid`.
This is option (a) from the reviewer's analysis — the projection is relay-aware.

In practice: when the relay bridges a server-mode DONE from agent B, it creates
an `EventLogEntry` with `agentDid = relay-did` and
`payload.originalActorId = agent-B-instance-id`. The commitment projection
checks `payload.originalActorId` against the commitment's obligor, not
`agentDid`. The relay DID is registered as a known relay during peer join
(relays identify themselves with a `RELAY` capability flag).

This approach is chosen over option (b) (mapping the actor DID into the
commitment record) because it preserves the commitment's obligor identity
faithfully — the obligor is still the agent that accepted the work, not the
relay. Option (c) (trust-the-relay, skip validation) is rejected because it
would silently accept a relay posting DONE on behalf of an agent that never
accepted the commitment — a correctness regression.

**What is NOT bridged:** Snapshots, vector clocks, and per-agent Merkle chains
are P2P-internal structures. Only domain-level content (messages, commitment
transitions, notifications) crosses the bridge. Server-mode records do not
acquire vector clocks; P2P entries do not acquire sequence IDs. Each side
retains its native ordering mechanism.

### Module responsibility boundary (p2p-api vs p2p-core vs api)

| Module | Owns | Does NOT contain |
|---|---|---|
| `api` (existing) | Server-mode SPIs: `ChannelStore`, `MessageStore`, `CommitmentStore`, `ChannelBackend`, `MessageObserver` | Any P2P types |
| `p2p-api` (new) | P2P SPIs only: `TransportProvider`, `DiscoveryProvider`, `StateReplicationStrategy`, `LedgerSyncStrategy`, `ConsistencyPolicy`, `PeerIdentityProvider` | Value types, implementations |
| `p2p-core` (new) | P2P value types: `VectorClock`, `MerkleHash`, `EventLogEntry`, `HybridLogicalClock`; P2P implementations: projections, Merkle sync protocol, CRDT types | Framework code, transport code |

`p2p-api` depends only on `api` (for the existing SPI patterns it extends).
`p2p-core` depends on `p2p-api`. Transport modules (`p2p-jgroups`, `p2p-libp2p`)
depend on `p2p-core`. This layering is strict — no cross-layer shortcuts.

`ConsistencyPolicy` does not replace `ChannelSemantic`. `ChannelSemantic` is
the channel's data model declaration (what kind of CRDT semantics its data
has). `ConsistencyPolicy` is the P2P runtime's implementation of how to enforce
those semantics in a gossip mesh. `ConsistencyPolicy` takes `ChannelSemantic`
as input and produces a replication strategy.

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
| **7** | `p2p-git` | Replicated shared state SPI — `GitStore` as a `LocalStore` for playbooks, case libraries, config; `GossipReplicationStrategy` as the default replication path |

Each phase is independently useful. Phase 2 delivers a working LAN mesh.
Phase 3 is the "easy to join" milestone. Phase 6 is the "torrent-like
internet mesh" milestone.

Tor/anonymous transport (D13 in decisions.md) is intentionally deferred — the
SPI architecture supports it without redesign, but pseudonymous identity
interacts with the commitment lifecycle and attestation system in ways that
require their own design spec. Filed as a separate future epic, not a phase
in the foundation.

Note: phases 1-4, 6-7 are Qhorus-only. Phase 5 (notifications) is a
separate multi-repo slot.

### Existing data migration policy

**Server-to-P2P migration of existing PostgreSQL data is not supported.**
The data models are fundamentally different:

| Dimension | Server mode | P2P mode |
|---|---|---|
| Entry identity | DB sequence ID | Content-addressed hash |
| Signing | None | Ed25519 DID signature |
| Ordering | Global sequence | Vector clock (causal) |
| Storage | JPA/PostgreSQL | In-memory + local store |

`MessageLedgerEntry` (sequence-based, DB-signed) cannot be trivially converted
to `EventLogEntry` (content-addressed, DID-signed). No migration tooling is
planned.

**Hybrid coexistence:** Organisations that want P2P benefits alongside
existing server-mode data run new P2P channels for new work. Existing data
stays in PostgreSQL; new P2P event log entries are in the gossip mesh. The
two are separate stores with separate query paths. Cross-query spanning both
stores (e.g., causal graph across PostgreSQL-backed and event-log-backed
entries) is not supported — each topology has its own query path.

**Clean start is the migration path.** Organisations adopting P2P mode
start new channels in P2P topology; historical data remains accessible
via the server-mode API for the lifetime of the PostgreSQL deployment.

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
| **Split brain commitments** | Isolate 2 peers: obligor posts DONE on one side, OBLIGATION_FAN_OUT fires EXPIRED on the other | After heal, projection applies type-based precedence (§5) — FULFILLED wins over EXPIRED; single terminal state |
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

| Library | Version | Purpose | Risk |
|---|---|---|---|
| JGroups | 5.5.x | Default gossip transport, reliable multicast, discovery | Low — 20+ years production use in Infinispan, WildFly |
| jgroups-raft | 2.0.0-Beta1 | Raft log consensus for `RaftLedgerSync` strategy (not BARRIER completion) | **HIGH — Beta qualifier, API in flux** |
| jvm-libp2p | 1.4.1 | Internet-wide transport, DHT, NAT traversal, GossipSub (Phase 6) | **MEDIUM — no known production deployments (D5)** |

### Library risk acknowledgements

**jgroups-raft 2.0.0-Beta1:** Beta qualifier means API changes between releases
are expected. The library is Jepsen-verified for linearizability, which is
significant validation, but its use in production consensus is a risk. It is
used only in the `RaftLedgerSync` strategy (not for BARRIER completion — see
§5). Mitigation: pin to Beta1, track stable release, use `RaftLedgerSync` only
in controlled LAN/cloud deployments (Phase 2–3). Gate internet-wide deployment
(Phase 6) on a stable jgroups-raft release. GitHub issue #TBD tracks the stable
release dependency.

**jvm-libp2p 1.4.1:** D5 explicitly notes "not aware of anyone using it in
production." This is a first-class concern for Phase 6 (internet-wide mesh).
The library is the only viable option for Kademlia DHT + GossipSub + QUIC in
Java without building from scratch. Mitigation: Phase 6 is gated behind
`-Pwith-libp2p`; extensive E2E testing (§11) validates NAT traversal and
gossip propagation before marking Phase 6 stable. If jvm-libp2p proves
unsuitable, the libp2p SPI allows substitution with a Netty-based custom
implementation.

**CRDT implementations:** No external CRDT library dependency. CRDT types
(PN-Counter, OR-Set, LWW-Register, G-Set) are built as framework-neutral POJOs
in `p2p-core`. The wurmloch-crdt reference library (last released 2018,
unmaintained) is not used. Custom implementation is the right approach here —
the CRDT types needed are well-understood, the implementations are small, and
embedding them eliminates a dead dependency risk. Property-based testing via
jqwik validates CRDT correctness.

---

## 13. Open Design Questions (GitHub Issues Required)

The following questions are explicitly deferred. Each must be resolved before
the phase that depends on it. GitHub issues will be filed for each.

| Issue | Blocks | Description |
|---|---|---|
| GitLedgerSync remote discovery | Phase 7 | How does a peer discover which Git repository backs a channel? Options: channel metadata encoding; relay-hosted registry; DHT-announced URL. |
| GitLedgerSync concurrent push | Phase 7 | Concurrent pushes to same branch fail. Options: branch-per-peer + merge node; rebase-on-conflict; use-cases limited to single-writer (playbooks have one author). |
| GitLedgerSync remote hosting | Phase 7 | Who holds the Git remote? Git hosting service (requires internet access), relay node (central server dependency), or one of the peers (SPOF). |
| LSeq unique ID allocation | Phase 2 | LSeq position IDs must be globally unique across concurrent inserts from different peers. How are IDs allocated without coordination? Options: UUID embedding, DID + counter composite. |
| jgroups-raft stable release | Phase 2–6 | jgroups-raft 2.0.0-Beta1 is not stable. Stable release required before `RaftLedgerSync` is eligible for production use in Phase 6. |

## References

- consumer-guide.md — existing channel semantics, speech acts, commitment lifecycle
- contributor-guide.md — module structure, dispatch gate, channel gateway
- `runtime-core` module — framework-neutral POJO pattern
- `mesh` module — existing relay node architecture
- `cluster` module — hash ring, write routing
- `agent-card-signing` module — Ed25519 identity
- `notification-bridge` module — commitment lifecycle to subscriptions
- Platform DID infrastructure — `did:key`, secp256k1
- `.notes/specs/p2p-foundation/shared-state-examples.md` — fsitrading and devtown validation tables
- `.notes/specs/p2p-foundation/decisions.md` — 13 architectural decisions (D1–D13) with rationale
- JGroups 5.5.x — https://jgroups.org/manual/index.html
- jgroups-raft — https://github.com/jgroups-extras/jgroups-raft
- jvm-libp2p — https://github.com/libp2p/jvm-libp2p
- ScaleCube Cluster — https://github.com/scalecube/scalecube-cluster
- CRDTs in Java (Baeldung) — https://www.baeldung.com/java-conflict-free-replicated-data-types

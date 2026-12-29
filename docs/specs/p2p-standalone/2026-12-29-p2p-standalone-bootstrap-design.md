# P2P Standalone Agent Bootstrap — Design Specification

**Branch:** issue-577-p2p-standalone
**Date:** 2026-12-29
**Status:** Draft
**Issue:** casehubio/qhorus#577
**Depends on:** P2P Foundation (casehubio/qhorus#570 — complete)

---

## 1. Goal and Milestone

Any JVM application adds one dependency and joins the P2P mesh. No Quarkus,
no CDI, no PostgreSQL, no configuration files. Generate a key, pick a
transport, join a channel, dispatch messages, honour commitments.

**Milestone:** "Easy to join" — a standalone Java agent joins the mesh,
creates channels, dispatches speech-act messages, tracks commitments, and
enforces channel protocols, all without a container.

### Use cases

| UC | Description | Lifecycle |
|----|-------------|-----------|
| Personal agent | Developer's code reviewer that listens and responds | Long-lived, active |
| CLI tool | Send a command, wait for response, exit | Short-lived, one-shot |
| Mule worker | Advertise capabilities, wait for work, execute | Long-lived, passive |
| Sensor/IoT | Publish data to LAST_WRITE channel periodically | Long-lived, persistent identity |
| Multi-agent collaboration | Ad-hoc mesh, multiple channels, commitments | Long-lived, active |

---

## 2. Module Structure

```
p2p-standalone (casehub-qhorus-p2p-standalone)
  → p2p-core (mandatory compile)
  → p2p-jgroups (optional — default transport, not transitive)
```

`p2p-standalone` is a composition layer at the same tier as `p2p-quarkus`.
It wires the existing P2P primitives into a usable runtime without CDI.
`p2p-jgroups` is `optional` scope — consumers explicitly add it (or add
an alternative transport) without exclusion surgery.

### Dependency chain

```
api (pure Java records, interfaces)
  ↑
p2p-api (SPI interfaces: TransportProvider, DiscoveryProvider, etc.)
  ↑
p2p-core (EventLog, VectorClock, CRDTs, MerkleTree, projections)
  ↑           ↑
p2p-jgroups   p2p-standalone
(transport)   (composition — QhorusPeer, P2PChannel, enforcement)
```

`p2p-standalone` depends on `p2p-core` (compile) and `p2p-jgroups`
(optional). Users add `p2p-jgroups` explicitly to get JGroups, or add
their own transport. `start()` fails with a clear error if no transport
is on the classpath.

---

## 3. QhorusPeer — Composition and Lifecycle

### Component graph

A running QhorusPeer owns and wires these components:

```
QhorusPeer
 ├── PeerIdentity (DID + KeyPair — this peer's identity)
 ├── Ed25519Identity (PeerIdentityProvider — resolves any did:key)
 ├── TransportProvider (JGroupsTransport — sends/receives)
 ├── DiscoveryProvider (JGroupsDiscovery — tracks active peers)
 ├── PeerLifecycle (OFFLINE → JOINING → ACTIVE → DEPARTING → OFFLINE)
 ├── ScheduledExecutorService (anti-entropy, heartbeat, deadlines)
 ├── EventLog controlLog (mesh metadata — CHANNEL_CREATED events)
 ├── ChannelRegistry (projects control log → known channels)
 ├── GossipAdapter (transport ↔ event logs, envelope routing)
 ├── AntiEntropyProtocol (periodic per-channel sync)
 ├── P2PProtocolEnforcer (protocol evaluation, ACL checks)
 ├── Map<channelId, EventLog> (per-channel event logs)
 └── Map<channelId, P2PChannel> (user-facing channel handles)
```

### Builder API

```java
QhorusPeer peer = QhorusPeer.builder()
    .identity(Ed25519Identity.generate())       // or .identity(loadedIdentity)
    .transport(JGroupsTransport.defaults())     // or .tcp(), or custom
    .capabilities("code-review", "test-runner") // optional
    .build();
```

**Required:** `identity` and `transport`.

**Optional:** `capabilities` (defaults to empty), `discovery` (derived from
transport if not set — `JGroupsDiscovery` auto-created for `JGroupsTransport`).

**Validation at `build()`:**
- Identity must be non-null
- Transport must be non-null
- If discovery not set, derive from transport type (fail if transport type
  has no default discovery — e.g., a custom `TransportProvider` without a
  corresponding `DiscoveryProvider` requires explicit discovery)

### Lifecycle

**`build()`** — validates required components, wires the object graph. Creates
internal components (control log, channel registry, gossip adapter, protocol
enforcer, scheduled executor). Does NOT start transport or join mesh.

**`start()`** — activates the peer:
1. Start transport (opens JGroups channel, joins cluster)
2. Start discovery (begin peer detection)
3. Register transport message handler → gossip adapter
4. Wait for peer discovery (configurable timeout, default 5s)
5. If peers found → sync control log via anti-entropy (learn existing channels)
   If no peers found → this peer is the mesh **founder**: skip sync,
   initialise control log with `MESH_CREATED` event (own DID + timestamp)
6. Replay channel registry from control log
7. Schedule periodic tasks (anti-entropy, heartbeat, commitment deadline)
8. Transition lifecycle → ACTIVE

**`stop()`** — graceful departure:
1. Transition lifecycle → DEPARTING
2. Broadcast departure announcement
3. Cancel scheduled tasks
4. Wait for grace period (configurable, default 30s — commitment transfer
   opportunity)
5. Stop transport (leave cluster)
6. Transition lifecycle → OFFLINE
7. Shut down executor service

**Error on `start()` or `stop()`** — if transport fails to start, `start()`
throws `PeerStartupException`. If transport fails to stop within timeout,
`stop()` force-closes and logs a warning.

---

## 4. GossipEnvelope — Channel Routing

### Design

`EventLogEntry` stays unchanged — no `channelId` field, no hash
recomputation, no existing test breakage. Channel routing is a transport
concern, handled by wrapping entries in an envelope:

```java
record GossipEnvelope(String channelId, EventLogEntry entry) {}
```

The gossip adapter serializes/deserializes envelopes. When an envelope
arrives, the adapter routes the entry to the per-channel EventLog identified
by `channelId`.

### Serialization format

The existing `GossipAdapter` serialization is extended:

```
[1 byte]  envelope version (0x01)
[2 bytes] channelId length
[N bytes] channelId (UTF-8)
[... ]    EventLogEntry fields (existing format)
```

### Routing

The gossip adapter maintains a reference to QhorusPeer's channel log map.
On incoming envelope:

1. Deserialize envelope → extract channelId and entry
2. Look up `EventLog` by channelId in the peer's channel map
3. If found → append entry to that log (verification happens inside EventLog)
4. If not found → discard. When the peer later joins that channel,
   anti-entropy sync recovers all missed entries from other peers.

The control log uses a well-known channelId: `"_control"`.

### Anti-entropy

Anti-entropy sync requests include the channelId. Each channel syncs
independently. The `AntiEntropyProtocol` is instantiated per channel.

---

## 5. Per-Channel Event Logs

QhorusPeer maintains `Map<String, EventLog>` — one log per channel plus
the control log (`"_control"`).

### Channel operations

**`peer.createChannel(name, semantic)`:**
1. Post `CHANNEL_CREATED` event to control log
2. Create new `EventLog` for this channel
3. Register in channel map
4. Return `P2PChannel` handle

**`peer.join(name)`:**
1. Look up channel in `ChannelRegistry` (control log projection)
2. If not found → wait for gossip to deliver `CHANNEL_CREATED` (with
   configurable timeout, default 10s). If timeout elapses, throw
   `ChannelNotFoundException`.
3. Create new `EventLog` for this channel
4. Register in channel map
5. Trigger anti-entropy sync for this channel (torrent-style catch-up)
6. Return `P2PChannel` handle

**`peer.leave(name)`:**
1. Remove from channel map
2. Cancel anti-entropy for this channel
3. Discard the `EventLog` instance
4. Optionally post a `PEER_LEFT` event to the channel

### Vector clock scope

Vector clocks remain global (per-agent counter, not per-channel). Entries
from different channels appear concurrent in causal ordering, which is
semantically correct — a message in channel A does not causally depend on
a message in channel B unless explicit cross-channel causality is added
(future work).

---

## 6. MessagePayload — Structured Payload Encoding

### Record

```java
public record MessagePayload(
    String target,            // DID (direct) or "role:X" (capability-matched)
    String correlationId,     // links request → response chain
    String content,           // the actual message content
    Map<String, String> headers  // extensible metadata
) {
    public String toJson() { ... }
    public static MessagePayload fromJson(String json) { ... }
}
```

Serialized as canonical JSON (via `JcsCanonicalizer` from
`agent-card-signing-core`) in `EventLogEntry.payload()`:

```json
{"content":"Review PR #42","correlationId":"550e8400-e29b-41d4-a716-446655440000","headers":{},"target":"role:code-review"}
```

**Canonicalization is required** because `EventLogEntry.payload()` is
included in the hash computation (`payload.getBytes(UTF_8)`). Different
Jackson configurations on different peers could produce semantically
identical but byte-different JSON, causing hash mismatches. `JcsCanonicalizer`
ensures deterministic field ordering — same canonical approach used for
agent card signing.

### Encoding rules

| Domain | eventType | payload content |
|--------|-----------|-----------------|
| MESSAGE | COMMAND, QUERY, RESPONSE, STATUS, DECLINE, HANDOFF, DONE, FAILURE, PROPOSE, EVENT | MessagePayload JSON |
| COMMITMENT | STATE_CHANGE | `commitmentId\|state\|obligorDid` |
| METADATA | CHANNEL_CREATED | JSON: `{"name", "semantic", "allowedTypes", "deniedTypes", "allowedWriters", "protocols"}` |

MESSAGE domain entries always use `MessagePayload` JSON. COMMITMENT and
METADATA entries use the existing pipe-delimited format for backward
compatibility with Phase 2 tests.

### Commitment payload extension

COMMITMENT entries are extended to include the obligor DID:
`commitmentId|state|obligorDid`

This enables the enhanced `CommitmentProjection` to produce full
`Commitment` objects (with obligor identity) for protocol enforcement.

---

## 7. P2PChannel — API Surface

### Core API

```java
public class P2PChannel {

    // --- Identity ---
    String name();
    ChannelSemantic semantic();

    // --- Speech-act dispatch (typed) ---
    void sendCommand(String target, String content);
    void sendQuery(String target, String content);
    void respond(String correlationId, String content);
    void sendStatus(String correlationId, String content);
    void decline(String correlationId, String content);

    // --- Commitment lifecycle ---
    String createCommitment(String obligorDid);
    void acknowledgeCommitment(String commitmentId);
    void fulfillCommitment(String commitmentId);
    void declineCommitment(String commitmentId);
    CommitmentState commitmentState(String commitmentId);

    // --- Generic escape hatch ---
    void dispatch(EventDomain domain, String eventType, String payload);

    // --- Subscription ---
    void subscribe(Consumer<EventLogEntry> listener);
    void subscribeMessages(Consumer<P2PMessage> listener);

    // --- Query ---
    List<EventLogEntry> entries();
    <S> S project(EventLogProjection<S> projection);
}
```

### Dispatch flow (sendCommand example)

```
1. Construct MessagePayload(target, autoCorrelationId, content, headers)
2. Build ProtocolContext from channel's event log:
   - Project recent MessageView entries
   - Project active Commitments
3. Evaluate channel protocols → list of advisories
4. If any advisory is BLOCKING → throw ProtocolViolationException
5. Serialize MessagePayload to JSON
6. Create EventLogEntry(MESSAGE, "COMMAND", payloadJson) — signed, hash-chained
7. Append to channel's EventLog
8. Create COMMITMENT/OPEN entry for the command's obligation. The
   OPEN entry uses the target as-is (DID or `role:X`). When a specific
   peer acknowledges, the ACKNOWLEDGED entry carries that peer's DID
   as the resolved obligor. The projection resolves the obligor on
   first acknowledgement.
9. Gossip both entries via GossipAdapter (wrapped in GossipEnvelopes)
```

### Subscription model

**Push:** `subscribe(listener)` registers a callback invoked for every
new entry appended to the channel's event log (from gossip or local
dispatch). `subscribeMessages(listener)` delivers `P2PMessage` records
for MESSAGE-domain entries:

```java
record P2PMessage(String sender, String eventType,
                   MessagePayload payload, Instant timestamp) {}
```

`P2PMessage` surfaces the essential fields from both `EventLogEntry`
(sender, eventType, timestamp) and the parsed `MessagePayload` (target,
correlationId, content, headers). Subscribers don't need to work with
raw event log entries for the common case.

**Pull:** `entries()` returns the full causal-ordered history.
`project(projection)` folds all entries through a projection.

### Consumer-side target filtering

Subscriptions receive ALL entries in the channel — gossip is epidemic
broadcast and every peer gets every entry. The filter cost scales
linearly with entry rate; acceptable for Phase 3 mesh sizes (2-50
peers). Target filtering is the subscriber's responsibility. Convenience:

```java
channel.subscribeMessages(msg -> {
    if (peer.isAddressedToMe(msg.payload())) {
        // handle
    }
});
```

`QhorusPeer.isAddressedToMe(MessagePayload)` checks:
- `target` matches this peer's DID (direct addressing), OR
- `target` matches `role:X` where X is in this peer's capabilities

---

## 8. Protocol Enforcement

### Architecture

```
P2PProtocolEnforcer
 ├── ProtocolRegistry (map of protocol name → ChannelProtocol instance)
 ├── MessageViewProjection (EventLogEntry → MessageView)
 ├── EnhancedCommitmentProjection (EventLogEntry → Commitment)
 ├── AllowedWritersPolicy (ACL check)
 └── MessageTypePolicy (type filtering)
```

### Dispatch gate (P2P-specific subset)

The full server-mode dispatch path has 23 steps. The P2P standalone
dispatch gate includes the pure-logic and projection-backed subset:

| # | Check | Classification | Included |
|---|-------|---------------|----------|
| 1 | Allowed writers ACL | Pure logic | Yes |
| 2 | Message type policy | Pure logic | Yes |
| 3 | Protocol evaluation | Pure logic + projection | Yes |
| 4 | Enforcement decision | Pure logic | Yes |
| — | Tenant validation | Not applicable in P2P | No |
| — | Rate limiting | Store-dependent | Phase 4 |
| — | Participation policy | CDI + store | Phase 4 |
| — | Obligor trust check | SPI + ledger | Phase 4 |
| — | Tracing | CDI structural | Phase 4 |

### Protocol evaluation

Protocols are evaluated pre-dispatch. The enforcer:

1. Looks up protocols registered on the channel
2. Builds `ProtocolContext` from event log projections:
   - `MessageViewProjection` projects recent `EventLogEntry` → `MessageView`
   - `EnhancedCommitmentProjection` projects → `Commitment` with full fields
3. Evaluates each `ChannelProtocol.evaluate(context)` → list of advisories
4. If any advisory has severity BLOCKING → dispatch is rejected

The four built-in protocols (`RequestResponseProtocol`,
`TaskCompletionProtocol`, `RoundRobinProtocol`,
`ContributionRequiredProtocol`) are framework-neutral POJOs — they run
unchanged in standalone mode.

**Type impedance constraint:** `MessageView` and `Commitment` carry
server-mode fields with no P2P equivalent (`MessageView.id` as Long,
`MessageView.actorType`, `Commitment.tenancyId`). Phase 3 protocols
must NOT inspect these fields. The four built-in protocols use only:
`sender`, `type`, `correlationId`, `content` — all projectable from
EventLogEntry. Any protocol that inspects server-only fields must NOT
be registered until a `P2PProtocolContext` is introduced in Phase 4.

### ProtocolContext construction

`ProtocolContext` is a record with: `channelId`, `channelName`,
`incomingType`, `sender`, `correlationId`, `incomingContent`,
`protocolParticipants`, `recentMessages (List<MessageView>)`,
`activeCommitments (List<Commitment>)`, `policyOverrides`.

The enforcer builds this from the event log before dispatch.

### MessageTypePolicy adaptation

`MessageTypePolicy.validate()` takes a JPA `Channel` entity. For P2P,
a lightweight `P2PChannelMetadata` record provides the same contract
(channel name, semantic, allowedTypes, deniedTypes, allowedWriters,
protocols). This metadata is set at channel creation and stored in the
control log's `CHANNEL_CREATED` event payload.

### New projections

**`MessageViewProjection`:** Projects `EventLogEntry` (MESSAGE domain)
into `MessageView` by deserializing `MessagePayload` JSON and mapping:

| MessageView field | Source | Notes |
|-------------------|--------|-------|
| sender | `entry.agentDid()` | |
| type | `MessageType.valueOf(entry.eventType())` | |
| content | `MessagePayload.content` | |
| correlationId | `MessagePayload.correlationId` | |
| target | `MessagePayload.target` | |
| createdAt | `entry.timestamp()` → Instant | HLC physical component |
| id | hash-derived long | Not a DB sequence — deterministic from entry hash |
| channelId | from envelope context | UUID derived from channel name |
| Other fields | defaults (null, 0, false) | JPA-specific — protocols don't use them |

Protocols use: sender, type, correlationId, content. The JPA-specific
fields (inReplyTo, replyCount, correctsMessageId, retraction) are not
used by the four built-in protocols.

**`EnhancedCommitmentProjection`:** Extends the existing
`CommitmentProjection` to produce full `Commitment` objects (with obligor
DID, requester DID, state, deadline) rather than `Map<String, CommitmentState>`.
Reads COMMITMENT domain entries and reconstructs the full commitment record.

---

## 9. did:key Self-Resolution

### Current behaviour

`Ed25519Identity.didFromPublicKey()` encodes `publicKey.getEncoded()`
(44-byte X.509 SubjectPublicKeyInfo DER) in base64url — a non-standard
encoding incompatible with external DID tooling (libp2p, Spruce DIDKit).

`resolvePublicKey(did)` looks up from a `ConcurrentMap`. Fails if the
DID is not registered — no self-resolution.

### Change — W3C-compliant did:key

**Encode (DID generation):** Follow the W3C `did:key` method specification:
1. Extract the raw 32-byte Ed25519 public key from the `PublicKey`
2. Prepend the multicodec varint `0xed01` (Ed25519 marker)
3. Base58btc-encode the 34-byte result
4. Prefix with `"did:key:z"` (multibase `z` = base58btc)

Result: `did:key:z6Mk...` strings, interoperable with standard DID tooling.

**Decode (key resolution):** `resolvePublicKey(did)`:
1. Strip `"did:key:z"` prefix
2. Base58btc-decode → 34 bytes
3. Strip 2-byte `0xed01` multicodec prefix → 32-byte raw key
4. Prepend 12-byte X.509 algorithm OID prefix for Ed25519
5. Construct `KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(result))`
6. Cache in keyStore for subsequent calls

This eliminates the need for key exchange protocols. Any peer's public key
can be derived from its DID. The cache avoids repeated decoding.

**base58btc dependency:** A small utility class (~50 lines) or single-class
implementation. Not in the JDK — must be provided in `p2p-core`.

**Migration cost:** None. No event logs contain DIDs yet — the encoding
change has zero backward compatibility impact. DID strings are part of
the EventLogEntry hash computation, so fixing the encoding before any
entries are persisted is essential.

---

## 10. Thread Safety Fixes

### EventLog

**Current:** `LinkedHashMap<String, List<EventLogEntry>>` for agentChains.
Concurrent `append()` from gossip thread + `causalOrder()` from user thread
causes `ConcurrentModificationException`.

**Fix:** Replace with `ConcurrentHashMap<String, CopyOnWriteArrayList<EventLogEntry>>`.
`CopyOnWriteArrayList` is appropriate because appends are infrequent
relative to reads (each gossip entry is one append; projections read the
full list). The write cost of copy-on-write is acceptable at P2P entry
rates.

### PeerLifecycle

**Current:** `volatile PeerState state` and `volatile Instant departureStarted`
are updated independently — not atomic. `ArrayList<Consumer<PeerLifecycleEvent>>`
for listeners — not thread-safe.

**Fix:** Compound immutable record under single `AtomicReference`:

```java
record LifecycleState(PeerState peerState, Instant departureStarted) {}
AtomicReference<LifecycleState> state = new AtomicReference<>(
    new LifecycleState(OFFLINE, null));
```

CAS on the compound record makes every transition atomic. Eliminates the
torn-read window where `departureStarted` is set but `state` hasn't
transitioned yet (causes NPE in `isWithinGracePeriod()` and spurious
`onReconnect()` guard failures). `CopyOnWriteArrayList` for listeners.

### Serialization utility

Extract shared byte serialization for `VectorClock` and `HybridLogicalClock`
from `EventLog`, `EventLogEntry`, and `GossipAdapter` into a shared
`P2PSerialization` utility class. Currently duplicated across three classes.

---

## 11. Background Scheduling

QhorusPeer creates a `ScheduledExecutorService` with minimum pool size 2
(one thread for network-bound anti-entropy, one for time-sensitive
monitoring — these task classes have incompatible latency profiles and
must not share a single thread) for:

| Task | Interval | Purpose |
|------|----------|---------|
| Anti-entropy sync | 5s (configurable) | Per-channel Merkle root comparison and entry sync |
| Peer heartbeat | 10s (configurable) | Detect crashed peers → trigger OBLIGATION_FAN_OUT |
| Commitment deadline | 30s (configurable) | Check for overdue commitments → post EXPIRED |

`start()` schedules all tasks. `stop()` cancels them and shuts down the
executor with a 5s grace period for in-flight tasks.

---

## 12. Security Constraints

### No payload confidentiality (Phase 3)

All peers in a channel receive all gossip entries, including full payload
content. P2P standalone in Phase 3 is for **trusted-peer meshes only**
(known operators). The "mule pool" pattern means all mules see all COMMAND
entries — this is a known property, not a defect.

Users must not place sensitive payloads in channels with untrusted peers.
This restriction must be documented in QhorusPeer Javadoc and README.

Per-channel encryption with capability-gated keys is the correct Phase 5+
approach.

### Vector clock wire size

VectorClock keys remain full DID strings (`Map<String, Long>`). At 10
peers: ~710 bytes per entry. At 50 peers: ~3.5KB per entry. Short-ID
mapping deferred to Phase 5 when real-world mesh sizes are measured.

---

## 13. API Surface Boundary

QhorusPeer is a **parallel API surface** to the server-mode `ChannelManager`
and `MessageDispatcher` facades. It does NOT implement or adapt those
interfaces. `ChannelManager` manages UUID-based, DB-backed channels.
`MessageDispatcher` returns `DispatchResult` with DB IDs. Neither
abstraction maps to P2P standalone where channels are event logs and
dispatch is gossip broadcast.

Adapter bridges between the two API surfaces are deferred to Phase 6+
when hybrid topology is in scope and both surfaces are stable.

---

## 14. Example Usage

### Personal agent (UC1)

```java
var identity = Ed25519Identity.generate();
var peer = QhorusPeer.builder()
    .identity(identity)
    .transport(JGroupsTransport.defaults())
    .capabilities("code-review")
    .build();

peer.start();

var channel = peer.join("project-alpha");
channel.subscribeMessages(msg -> {
    if (peer.isAddressedToMe(msg.payload()) && "COMMAND".equals(msg.eventType())) {
        String review = reviewCode(msg.payload().content());
        channel.respond(msg.payload().correlationId(), review);
    }
});

// later...
peer.stop();
```

### CLI tool (UC2)

```java
var peer = QhorusPeer.builder()
    .identity(Ed25519Identity.generate())
    .transport(JGroupsTransport.defaults())
    .build();

peer.start();
var channel = peer.join("project-alpha");

var latch = new CountDownLatch(1);
channel.subscribeMessages(msg -> {
    if ("RESPONSE".equals(msg.eventType())) {
        System.out.println(msg.payload().content());
        latch.countDown();
    }
});

channel.sendCommand("role:code-review", "Review PR #42");
latch.await(30, TimeUnit.SECONDS);
peer.stop();
```

### Mule worker (UC3)

```java
var peer = QhorusPeer.builder()
    .identity(Ed25519Identity.generate())
    .transport(JGroupsTransport.defaults())
    .capabilities("gpu-inference", "code-review")
    .build();

peer.start();
var workChannel = peer.join("work-queue");

workChannel.subscribeMessages(msg -> {
    if (peer.isAddressedToMe(msg.payload()) && "COMMAND".equals(msg.eventType())) {
        workChannel.acknowledgeCommitment(msg.payload().correlationId());
        String result = execute(msg.payload().content());
        workChannel.fulfillCommitment(msg.payload().correlationId());
        workChannel.respond(msg.payload().correlationId(), result);
    }
});
```

---

## 15. Scope Boundary

### In scope (Phase 3)

- `p2p-standalone` Maven module
- `QhorusPeer` builder, lifecycle, composition
- `P2PChannel` with speech-act typed API
- `GossipEnvelope` channel routing
- `MessagePayload` structured encoding
- `P2PProtocolEnforcer` with pure-logic checks
- `MessageViewProjection` and `EnhancedCommitmentProjection`
- `did:key` self-resolution in `Ed25519Identity`
- Thread safety fixes in `EventLog` and `PeerLifecycle`
- Serialization utility extraction
- Background scheduling (anti-entropy, heartbeat, deadline)
- W3C-compliant did:key encoding (base58btc)
- JCS canonicalization for MessagePayload
- Founder detection (first-peer bootstrap)
- base58btc utility class
- Confidentiality documentation (trusted-mesh-only constraint)

### Out of scope (Phase 4+)

- CDI-dependent dispatch checks (rate limiting, participation, trust)
- Quarkus extension and config binding
- Persistence to local store (SQLite, RocksDB) — Phase 3 is in-memory only
- Semantic-specific channel optimisations (LAST_WRITE replication, COLLECT merging)
- Cross-channel causal ordering
- Snapshots and snapshot verification
- Relay node integration
- Payload confidentiality / per-channel encryption
- Vector clock short-ID mapping
- P2PProtocolContext (typed P2P alternative to ProtocolContext)
- Adapter bridge to ChannelManager/MessageDispatcher

---

## 16. References

- P2P Foundation design spec: `docs/specs/p2p-foundation/2026-12-28-p2p-casehub-foundation-design.md`
- Foundation decisions (D1-D13): `.notes/specs/p2p-foundation/decisions.md`
- Phase 3 decisions (D14-D27): `.notes/specs/issue-577-p2p-standalone/decisions.md`
- Codebase grounding model: `.notes/specs/p2p-foundation/codebase-model.md`
- Deferred items: `.notes/specs/p2p-foundation/deferred-items.md`
- Use cases: `docs/specs/p2p-foundation/use-cases.md`
- Phase 2 integration test: `p2p-jgroups/.../TwoNodeMeshIntegrationTest.java`
- PeerIdentityProvider ↔ InstanceActorIdProvider: casehubio/qhorus#571

# P2P Phase 7: Replicated Shared State SPI — Design Specification

**Branch:** issue-580-p2p-git-backed-ledger-sync
**Date:** 2026-12-30
**Status:** Draft
**Issue:** casehubio/qhorus#580

---

## 1. Vision and Scope

Qhorus gains a **replicated shared state layer** alongside the existing event
log. The event log handles coordination events (messages, commitments, speech
acts) with accountability. The replicated shared state handles data (documents,
config, database records, blackboard state) with convergence.

Agents interact with named **collections** — each collection is a replicated
data set with a declared conflict resolution semantic and a pluggable local
destination. Collections use the existing gossip transport for replication by
default, with optional backends (Git, Infinispan) for specific deployment
needs. Self-replicating destinations (Git repos, replicated databases) handle
their own sync.

The reactive notification model supports agent-based collaboration: agents
subscribe to collections and get callbacks when data changes, enabling the
blackboard pattern where agents react to shared state updates from other agents.

### Key distinction from channels

Channels carry messages (speech acts, coordination). Collections carry data
(current state). One is "send a message," the other is "read/write data."
They share gossip transport infrastructure but serve different purposes.

### Scope of this phase

- SPI interfaces in `p2p-api`
- Gossip replication default in `p2p-core`
- `FolderStore` and `KeyValueStore` default local stores in `p2p-core`
- `p2p-git` module with `GitStore` (optional, self-replicating)
- Ledger integration (DATA domain events, configurable per collection)
- Reactive notification contract (`CollectionListener`)
- Subscription-based selective replication
- `p2p-quarkus` and `p2p-standalone` wiring extensions

---

## 2. Decisions Summary

| # | Decision | Choice |
|---|----------|--------|
| D1 | SPI shape | Unified Collection SPI (`LocalStore` + `ReplicationStrategy`) |
| D2 | Conflict resolution | Dedicated `CollectionSemantic` enum (LAST_WRITE, COLLECT, APPEND) — not `ChannelSemantic` |
| D3 | Module layout | Gossip default in `p2p-core`, optional backends in own modules |
| D4 | Ledger accountability | Configurable per collection, default on |
| D5 | Reactive notifications | `CollectionListener` (onChanged + onConverged + onPeerSynced) |
| D6 | Selective replication | Explicit subscribe per collection, targeted gossip |

Full decision records with rationale and trade-offs:
`.notes/specs/issue-580-p2p-git-backed-ledger-sync/decisions.md`

---

## 3. SPI Architecture

Two independent extension points compose via `ReplicatedCollection`:

```
ReplicatedCollection<K, V>
├── LocalStore<K, V>           — where data lands on each peer
│   ├── FolderStore            — filesystem (p2p-core)
│   ├── KeyValueStore          — in-memory map (p2p-core)
│   ├── DatabaseStore          — JDBC/JPA rows (p2p-quarkus, future)
│   └── GitStore               — self-replicating Git repo (p2p-git)
│
├── ReplicationStrategy        — how changes move (optional for self-replicating stores)
│   ├── GossipReplication      — epidemic gossip via existing transport (p2p-core, default)
│   ├── InfinispanReplication   — strong consistency, small clusters (future)
│   └── (none)                 — self-replicating store handles its own sync
│
├── CollectionSemantic         — conflict resolution (LAST_WRITE, COLLECT, APPEND)
│                                 Dedicated enum, not ChannelSemantic — see rationale below
│
├── ChangeOrigin               — LOCAL | REMOTE | EXTERNAL
│
├── CollectionListener<K, V>   — reactive callbacks
│   ├── onChanged(key, value, origin)
│   ├── onConverged(key, value)  — local quiescence signal (advisory)
│   └── onPeerSynced(peer)     — specific peer caught up
│
└── CollectionDescriptor       — name, semantic, audited flag
```

### SPI interfaces

The collection SPI is split across two modules following the existing p2p-api/p2p-core boundary (foundation spec §8): `p2p-api` contains only pure-Java interface types with no dependency on `p2p-core` value types; `p2p-core` contains value types (`MerkleHash`, `HybridLogicalClock`) and their implementing records.

**In `p2p-api`:**

```java
interface ReplicatedCollection<K, V> {
    void put(K key, V value);
    V get(K key);                      // throws CollectionConflictException if key is in conflict
    Optional<V> tryGet(K key);         // returns Optional.empty() if key absent or in conflict
    void delete(K key);
    void subscribe(CollectionListener<K, V> listener);
    CollectionDescriptor descriptor();
}

interface LocalStore<K, V> {
    void write(K key, V value);
    V read(K key);
    void remove(K key);
    boolean isSelfReplicating();
    void triggerSync();
    // Self-replicating stores call this when external changes arrive (e.g. Git fetch).
    // ReplicatedCollection registers itself here; gossip notification is the caller's concern.
    void registerChangeListener(BiConsumer<K, V> listener);
}

interface CollectionSerializer<K, V> {
    byte[] serializeValue(V value);
    V deserializeValue(byte[] bytes);
    String serializeKey(K key);    // key → storage path; must produce a valid filename for FolderStore
    K deserializeKey(String key);
}

// Thin transport-boundary type: no p2p-core types (MerkleHash, HybridLogicalClock).
// CollectionChange (in p2p-core) implements this and adds typed fields internally.
interface CollectionEvent {
    String collectionName();
    String key();
    byte[] value();
    ChangeType changeType();    // PUT | DELETE
    String agentDid();
    byte[] contentHash();       // SHA-256 of value bytes
    byte[] signedPayload();     // concatenation of all signed fields (see below)
    byte[] signature();         // Ed25519 sign(signedPayload(), agentKey)
}
// signedPayload() returns: collectionName + key + value + changeType + hlcBytes.
// HLC is included in the signed data even though CollectionEvent does not expose
// it as a typed field — the raw bytes are embedded in signedPayload() by the
// CollectionChange implementation. Verifiers call:
//   Ed25519.verify(event.signedPayload(), event.signature(), resolveKey(event.agentDid()))
// No need to reconstruct signed fields from individual accessors.

interface ReplicationStrategy {
    void propagate(CollectionEvent event);
    void onReceived(Consumer<CollectionEvent> handler);
    void syncPeer(PeerInfo peer);
}

enum ChangeOrigin {
    LOCAL,       // Write originated from this peer's own put()/delete()
    REMOTE,      // Write arrived via replication from another peer
    EXTERNAL     // Write detected from external source (e.g., Git commit by human)
}

interface CollectionListener<K, V> {
    void onChanged(K key, V value, ChangeOrigin origin);
    // Local quiescence signal: fires when no conflicting update for key K has been
    // received in the last N seconds (configurable, default 5s). Advisory only.
    default void onConverged(K key, V lastKnownValue) {}
    default void onPeerSynced(PeerInfo peer) {}
    // Fires when an unresolvable merge conflict is detected (e.g. Git 3-way merge
    // failure). Key is quarantined — get() throws, tryGet() returns empty.
    default void onConflict(K key) {}
    // Fires when a self-replicating store fails to push a local commit to the
    // remote. The write is locally durable but not yet remotely replicated.
    // Never fires for gossip-replicated stores.
    default void onPushFailed(K key, Exception cause) {}
}
```

**In `p2p-core`:**

```java
// Full record with p2p-core value types. Lives in p2p-core because HybridLogicalClock
// and MerkleHash are p2p-core types (foundation spec §8).
record CollectionChange(
    String collectionName,
    String key,
    byte[] value,
    ChangeType changeType,
    HybridLogicalClock hlc,
    String agentDid,
    byte[] contentHash,   // SHA-256 of value bytes (not MerkleHash — no p2p-api dependency)
    byte[] signature      // Ed25519 over (collectionName, key, value, changeType, hlc)
) implements CollectionEvent {}
```
```

### Builder API

```java
mesh.collection("playbooks")
    .semantic(CollectionSemantic.LAST_WRITE)
    .store(FolderStore.at(Path.of("/data/playbooks")))
    .replication(GossipReplication.INSTANCE)
    .audited(true)
    .build();  // serializer defaults to JSON (Jackson ObjectMapper)

mesh.collection("compliance-templates")
    .semantic(CollectionSemantic.APPEND)
    .store(GitStore.repo(Path.of("/data/compliance"), "origin"))
    .serializer(YamlCollectionSerializer.INSTANCE)
    .audited(true)
    .build();

mesh.collection("config")
    .semantic(CollectionSemantic.LAST_WRITE)
    .store(KeyValueStore.inMemory())
    .replication(GossipReplication.INSTANCE)
    .serializer(ProtobufCollectionSerializer.forSchema(ConfigProto.getDescriptor()))
    .audited(false)
    .build();
```

`.serializer(CollectionSerializer<K,V>)` is optional. When omitted, a default
JSON serializer (Jackson) is used. The serializer governs: (a) how typed `V`
values become `byte[]` for transport and storage; (b) how `K` keys become path
strings for `FolderStore` filenames.

### Consumer API

```java
ReplicatedCollection<String, byte[]> playbooks = mesh.get("playbooks");
playbooks.put("deploy-checklist.yaml", content);
byte[] checklist = playbooks.get("deploy-checklist.yaml");
playbooks.subscribe((key, value, origin) -> {
    // react to changes — blackboard pattern
});
```

### Multiple backends active simultaneously

A single mesh can have multiple `LocalStore` and `ReplicationStrategy`
implementations active at the same time. Each collection declares its own
combination. There is no global "pick one backend" setting.

The mesh manages a registry of active collections. Adding a new `LocalStore`
or `ReplicationStrategy` implementation means adding a module to the
classpath — no reconfiguration of existing collections needed.

### Per-peer heterogeneity

Different peers in the same mesh can use different `LocalStore`
implementations for the same collection. Peer A stores playbooks on the
filesystem (`FolderStore`), peer B stores them in a database
(`DatabaseStore`). The replication strategy moves the data; each peer's
local store is its own concern. The only contract is that the serialized
representation (`byte[]`) is the same across peers. Serialization happens
at the `ReplicatedCollection` boundary — the SPI interfaces use typed
`<K, V>` generics, while the transport (`CollectionEvent`) uses `byte[]`.
`CollectionSerializer<K, V>` handles the conversion. The same serializer
class must be deployed on all peers for a given collection; using incompatible
serializers across peers produces unreadable `byte[]` values.

**Store type heterogeneity vs replication path heterogeneity:** Different peers
may use different `LocalStore` implementations (FolderStore, KeyValueStore) for
the same collection — this is fully supported. Different peers using different
*replication path* backends for the same collection (e.g., peer A via
GossipReplication, peer B via GitStore self-replication) is supported with an
explicit coupling: GitStore peers act as the bridge between Git commits and
gossip-replication peers. When GitStore detects new commits, it converts each
changed file to a `CollectionEvent` and gossips it to subscribed FolderStore/
KeyValueStore peers. This requires at least one GitStore peer for the collection
to be reliably online; FolderStore peers do not receive Git-originated changes
while all GitStore peers are offline. See §5 for the full bridge protocol.

### CRDT state persistence

Collections use CRDTs for conflict resolution. The CRDT state — not the
projected value — must be persisted in the `LocalStore` across restarts.
Losing CRDT internal state causes divergence: an `OrSet` that loses its
UUID tag map cannot reconstruct the correct element membership after merge
with peers that hold the full tag history.

Each semantic maps to a CRDT with specific persistence requirements:

| Semantic | CRDT | What must be persisted | What `get()` returns |
|----------|------|------------------------|----------------------|
| `LAST_WRITE` | `LwwRegister<V>` | value + HLC timestamp + agentDid tiebreaker | value with highest HLC |
| `APPEND` | `GSet<V>` | full element set (grow-only — append never removes) | all elements (insertion order by HLC) |
| `COLLECT` | `OrSet<V>` | full element-to-UUID-tags map (removed elements are absent — no tombstones; `remove()` deletes the entry entirely) | `lookup()` — elements present in the map (add-wins: a concurrent `add` on another peer restores a removed element after merge) |

The `LocalStore` persists CRDT state as an opaque `byte[]` sidecar alongside
the projected value. The sidecar is keyed by the same key as the value, with a
`.crdt` suffix for `FolderStore` (e.g., `deploy-checklist.yaml.crdt`) and a
separate map entry for `KeyValueStore`.

**Write ordering:** When applying an incoming `CollectionEvent`,
`GossipReplicationStrategy` reads the current CRDT sidecar, merges the incoming
delta using the appropriate CRDT's `merge()` method, and writes the updated
CRDT sidecar. The sidecar is the **single durable write** and the source of
truth. The projected value (what `LocalStore.read(key)` returns) is derived
from the sidecar on each read. For `FolderStore`, the sidecar write uses
write-to-temp + atomic rename (POSIX `rename(2)`) to prevent partial writes
on crash. If the process crashes after sidecar write, the projected value
is re-derived from the sidecar on next read — no inconsistency is possible.

**Canonical sidecar serialization:** Anti-entropy compares Merkle tree roots
built over `(key, SHA-256(crdtState))` leaves. Two peers with logically
identical CRDT state must produce byte-identical sidecar serializations —
otherwise anti-entropy perpetually detects false divergence, triggering
unnecessary state transfer on every cycle and preventing `onConverged` from
firing.

The existing CRDT implementations use `Map.copyOf()` and `Set.copyOf()`,
which do not guarantee iteration order. `CrdtSidecarSerializer` enforces
canonical byte ordering:

- **Maps** (`OrSet.elements`, `PnCounter.increments/decrements`): keys
  serialized in lexicographic order of their string representation
- **Sets** (`GSet.elements`, OrSet UUID tags): elements serialized in
  lexicographic order of their string representation
- **Numeric values** (`PnCounter` counters): big-endian fixed-width encoding

Two peers that arrive at the same logical CRDT state via different merge
paths produce identical sidecar bytes and identical Merkle tree roots.

After restart, a peer reads CRDT sidecars from its `LocalStore` and rebuilds
in-memory CRDT state. Anti-entropy syncs changes that arrived during downtime.
For `APPEND`/`COLLECT` semantics, the element set and UUID tag map are
fully preserved — no divergence after restart.

**Transport delta encoding:** `CollectionChange.value` carries the CRDT delta
state serialized as bytes, not necessarily the projected application value.
For `LAST_WRITE`, `CollectionChange.value` contains **only the application
value bytes** — the HLC timestamp and agentDid tiebreaker travel in the
separate `CollectionChange.hlc` and `CollectionChange.agentDid` fields, not
embedded in `value`. This ensures `contentHash = SHA-256(value)` matches
`SHA-256(localStore.read(key))` for LAST_WRITE (see §6 "Hash contract").
For `APPEND`, the delta is the new element being added (a single GSet entry).
For `COLLECT`, the delta is the specific mutation (a UUID-tagged add or remove
for OrSet). Applying the same delta twice is idempotent by CRDT design:
LwwRegister merges to the max HLC; GSet ignores duplicate elements; OrSet
unions identical UUID tag sets (a no-op). This means epidemic gossip's natural
multi-delivery is handled implicitly by CRDT merge — no separate
deduplication layer is needed.

### Builder validation rules

Builder validation enforces constraints at `build()` time before any network
activity begins:

1. `audited(true)` + `KeyValueStore.inMemory()` → `IllegalStateException`.
   Audited collections require a durable `LocalStore` so content can be
   verified against the event log audit trail after a restart. An in-memory
   store destroys content on restart, making the hash reference in the
   event log unverifiable.

2. Self-replicating store (`.isSelfReplicating() == true`) + explicit
   `.replication(...)` → `IllegalStateException`. Self-replicating stores own
   their sync path; adding a GossipReplication layer creates double-sync and
   incorrect accountability attribution (the gossip path would re-sign writes
   with a different peer's key than the original author).

### FolderStore key constraint

`FolderStore` maps keys to filesystem path components via
`CollectionSerializer.serializeKey(K)`. The result must be a valid filename
(no path separators, no null bytes). The default JSON serializer calls
`key.toString()`, which is valid for `String`, `UUID`, and simple value types.
Complex key types require a custom serializer. `FolderStore<UUID, byte[]>`
works out of the box — `UUID.toString()` produces valid filenames.

### Why `CollectionSemantic` is a dedicated enum, not `ChannelSemantic`

`ChannelSemantic` has six values: APPEND, COLLECT, BARRIER, EPHEMERAL,
LAST_WRITE, BROADCAST. Collections use a dedicated `CollectionSemantic` enum
with three: LAST_WRITE, COLLECT, APPEND. The remaining three are excluded
because they describe coordination patterns, not data convergence strategies:

| `ChannelSemantic` value | Why it does not apply to collections |
|------------------------|--------------------------------------|
| **BARRIER** | "Releases only when all declared contributors have written." BARRIER is a coordination gate — it blocks until a declared contributor set has responded. Collections are persistent data stores with read/write semantics; they have no concept of "declared contributors" or "releases." If agents need a gate over collection writes, they use a BARRIER channel whose completion event triggers the collection read. |
| **EPHEMERAL** | "Visible to next reader only, then cleared." This contradicts the persistent `LocalStore` model — a data store that clears on read is not a replicated state container. EPHEMERAL is a routing hint mechanism for channels, not a convergence semantic. |
| **BROADCAST** | "Fan-out to all members, fire-and-forget." BROADCAST implies no persistence and no convergence — the message is delivered once and discarded. Collections persist state and converge across peers. Fire-and-forget data delivery is what the event log's gossip already provides. |

The builder API enforces this at compile time: `.semantic()` takes a
`CollectionSemantic`, not a `ChannelSemantic`. The existing
`ConsistencyPolicy.strategyFor(ChannelSemantic)` pipeline is unaffected —
it continues to map all six channel semantics to `ChannelMergeStrategy`
instances for channel replication. Collections do not go through
`ConsistencyPolicy` at all; their conflict resolution is determined directly
by `CollectionSemantic` within `ReplicatedCollection`.

### ChangeOrigin synthesis

`LocalStore.registerChangeListener(BiConsumer<K, V>)` does not include
`ChangeOrigin` — the store knows only that data changed, not how it arrived.
`ReplicatedCollection` synthesizes the origin when bridging to
`CollectionListener.onChanged`:

| Source of change | `ChangeOrigin` value |
|-----------------|---------------------|
| This peer called `put()`/`delete()` | `LOCAL` |
| `ReplicationStrategy.onReceived()` delivered a remote change | `REMOTE` |
| `LocalStore.registerChangeListener` fired (self-replicating store detected external change, e.g. Git fetch with no mesh-originated author) | `EXTERNAL` |

For GitStore: a `registerChangeListener` callback is classified as `REMOTE`
when the commit's author email matches a known mesh peer's
`<agentDid>@qhorus-p2p` convention, and `EXTERNAL` when the author email
does not match any mesh peer (indicating a commit authored outside the mesh —
see §6 "Externally-authored commits").

---

## 4. Gossip Replication — the Default Strategy

`GossipReplicationStrategy` reuses existing p2p-core infrastructure. No new
transport — changes ride the same JGroups/libp2p gossip the event log uses.

### Change propagation

1. Agent writes to a collection via `put(key, value)`
2. The `LocalStore` persists locally
3. `GossipReplicationStrategy` wraps the change in a `CollectionEnvelope`
   and broadcasts with message type `"COLLECTION_CHANGE"`, pushing to N random
   subscribers (fan-out, default 3)
4. Recipients verify signature and contentHash, persist to their `LocalStore`,
   push to N more subscribers
5. Convergence in O(log n) rounds
6. Anti-entropy: periodic Merkle root comparison between subscribers catches
   missed changes

### Change representation and transport

Collection changes ride the same JGroups/libp2p gossip transport as event log
entries but use a **separate message type** — `"COLLECTION_CHANGE"` vs
`"GOSSIP_ENVELOPE"`. A new `MessageDispatcher` sits in front of `GossipAdapter`
and routes on message type before `GossipAdapter.handleIncoming()` is reached.
`GossipAdapter` itself is not modified — it retains its `"GOSSIP_ENVELOPE"`-only
responsibility. `CollectionEnvelope` (in `p2p-core`) wraps a `CollectionChange`
for transport:

```java
// p2p-core — transport wrapper
record CollectionEnvelope(CollectionChange change) {
    byte[] serialize() { ... }
    static CollectionEnvelope deserialize(byte[] data) { ... }
}
```

Transport routing in `MessageDispatcher` (new, in `p2p-core`):
```java
public void handleIncoming(TransportMessage msg) {
    switch (msg.type()) {
        case "GOSSIP_ENVELOPE"    -> gossipAdapter.handleIncoming(msg);
        case "COLLECTION_CHANGE"  -> collectionRegistry.handleIncoming(msg);
        default                   -> log.warn("Unknown message type: {}", msg.type());
    }
}
```

`MessageDispatcher` is registered as the single incoming transport handler.
`GossipAdapter` and `GossipReplicationStrategy` are both registered with
`MessageDispatcher`; neither receives messages directly from the transport.
This keeps `GossipAdapter` unchanged and avoids the silent-drop risk: unknown
message types are logged as warnings, not silently discarded.

**Security:** Every `CollectionChange` is signed by the author's DID key
(Ed25519 over `collectionName + key + value + changeType + hlc`). Recipients
MUST verify the signature before persisting. Recipients MUST also verify that
`SHA-256(value) == contentHash`. Changes that fail either check are silently
dropped. For audited collections, recipients additionally verify that the
contentHash in the event log matches the received value.

### Sync for joining peers

When a peer subscribes to a collection for the first time, initial state
transfer uses a generalized `ChunkedSyncProtocol<T>` — Merkle tree comparison
to find what's missing, chunked download from multiple existing subscribers.
`ChunkedSyncProtocol` is generalized from `EventLogEntry`-specific to work
with any content-addressed item type `T` that has a `byte[] hash()` method.
For collections, `T` is a key-value snapshot entry (key + value bytes +
SHA-256 hash of value). The protocol mechanics (Merkle root exchange, missing
set computation, chunked response) are identical.

**Merkle tree structure for collections vs event log:** The event log's Merkle
tree is built over a sequential entry chain (order-preserving, entry hashes
depend on predecessor). The collection Merkle tree is built over an unordered
`(key, SHA-256(crdtState))` leaf set — a simple hash-of-sorted-leaves tree,
not a chain. Two peers with identical CRDT state for all keys produce identical
tree roots; a root mismatch triggers key-by-key diff to find divergent keys.
The generalized `ChunkedSyncProtocol<T>` accepts either `MerkleTree` variant
through a `MerkleTreeStrategy` parameter.

**Generalizing `ChunkedSyncProtocol` is a breaking change** to the existing
class: `SyncRequest.knownHashes()` currently holds `Set<MerkleHash>` and
`SyncResponse.missingEntries()` currently returns `List<EventLogEntry>`. After
generalization, these become `Set<byte[]>` and `List<T>` respectively. All
existing callers (`AntiEntropyProtocol`) must be updated to pass the
`EventLogEntry` type parameter. This is a mechanical change, not a semantic
one — the protocol behavior is unchanged.

### Join window and gap handling

The window between subscribe and state-transfer completion is a potential gap:
peers that haven't yet received the new subscriber's subscription announcement
do not gossip new changes to it.

Handling: after initial state transfer completes, the subscribing peer
immediately runs anti-entropy against all known subscribers. Anti-entropy
finds any keys whose `crdtState` hash differs from the peer's snapshot and
fetches the missing state. The gap is bounded by the anti-entropy interval
(default 30s) — not permanent. The peer's first `onPeerSynced` callback fires
after the post-join anti-entropy round confirms the peer is fully caught up.

### Convergence notification

`onConverged(K key, V lastKnownValue)` is a local quiescence signal, not a
global acknowledgement. It fires when this peer has not observed a conflicting
update (a newer PUT or DELETE for the same key) for the last N seconds
(configurable, default 5s). This is purely local state — no subscriber tracking,
no ack gossip, no global state required. The notification is advisory: agents
that need correctness guarantees must use a consensus protocol (not in scope for
this phase). The `lastKnownValue` parameter allows callers to act on the
converged value without a subsequent `get()` that might return a newer write.

### Transport prioritization

The same transport cluster carries both event log entries and collection changes.
Message type discriminates routing — `"GOSSIP_ENVELOPE"` for event log entries,
`"COLLECTION_CHANGE"` for collection changes. No separate transport cluster or
socket needed.

Large collection content in the gossip path can starve event log delivery,
violating the obligation lifecycle guarantee ("a COMMAND dispatched to a channel
opens an obligation that is fulfilled, declined, or expired within one scheduler
cycle — no silent drops"). To prevent this:

- `CollectionChange` payloads ≤ 64 KB are sent inline.
- Payloads > 64 KB: the `CollectionChange` carries the content hash only
  (the value field holds a size-prefixed hash marker). The receiving peer
  fetches the full content via point-to-point request to the sender or any
  peer known to have it. This bounds per-message gossip overhead regardless
  of content size and prevents collection replication from head-of-line
  blocking event log gossip.

### Subscription and selective replication

There are two related but distinct subscription concepts:

- **Replication subscription** (`mesh.subscribe("collection-name")`) — tells
  the mesh this peer wants data for this collection. Gossip only targets
  subscribed peers. Subscription state is gossiped so other peers know who
  wants what.
- **Change listener** (`collection.subscribe(CollectionListener)`) — registers
  a callback fired when data arrives or changes locally.

**Calling `collection.subscribe(listener)` implicitly activates replication
subscription** if not already active. There is no case where a listener fires
on data that has not been subscribed — registering a listener is the
user-facing primitive; the replication subscription is an implementation
consequence. Calling `mesh.subscribe("name")` explicitly (without a listener)
enables data delivery without callbacks — useful for pre-fetching.

Unsubscribed data does not arrive. A peer that has not called either form of
subscribe for a collection receives no replication traffic for it.

---

## 5. GitStore — Optional Self-Replicating Backend

`GitStore` is one of several `LocalStore` implementations. It is for teams
that already have Git infrastructure and want human-readable versioning for
document-oriented content. It is not serverless — it requires a Git remote.

The default path is Section 4: gossip-replicated `FolderStore` or
`KeyValueStore`, fully serverless, no external dependencies.

### Write path

1. Agent calls `put("template.yaml", content)`
2. `GitStore` writes the file to the working tree on the peer's
   DID-namespaced branch (`refs/peers/<base58-agentDid>/main`)
3. Commits locally with agent DID encoded in the commit author email
   (convention: `<agentDid>@qhorus-p2p`) — see §6 for attribution
4. **Fires `onChanged` to local listeners immediately** — the write is
   locally durable at this point (committed to the peer's branch)
5. Asynchronously pushes to the configured remote
6. If push succeeds: no further action
7. If push fails: fires `onPushFailed(key, cause)` to listeners; the commit
   remains local and is retried on the next write or on `triggerSync()`

**`onChanged` fires on local commit (step 4), not on successful push.**
GitStore provides local durability immediately. Remote durability is async.
Consumers that require remote confirmation before proceeding must listen for
the absence of `onPushFailed`. This decoupling is intentional: blocking
`onChanged` on remote push would couple local write latency to network
availability, which is unacceptable for locally-consistent writes.

### Read path (sync)

1. `GitStore` periodically fetches from the remote (configurable interval,
   default 30s)
2. On new commits: pulls, merges (fast-forward or strategy-based), updates
   local files
3. Fires `onChanged` for each changed file to local listeners
4. Posts DATA domain event to the event log if `audited(true)`

### Conflict resolution

Git's native merge handles most file conflicts. For true concurrent edits
to the same file, the collection's `CollectionSemantic` determines resolution:

- **LAST_WRITE**: accept the commit with the later HLC timestamp. `git push
  --force` from the winning peer (retry until it succeeds; the losing peer
  pulls and discards its version on the next fetch). Single-writer deployments
  avoid this entirely.
- **APPEND**: use branch-per-peer (each peer writes to its own named branch,
  e.g. `refs/peers/<base58-agentDid>/main`). A periodic reconciliation process
  on each peer merges all peer branches into `main`. This is safe because
  APPEND never discards — merge brings both sides in. No push conflicts
  possible since each peer owns its branch exclusively.
- **COLLECT**: treat the collection file as a set document (JSON array or
  YAML list). Use branch-per-peer (same as APPEND). The merge combines by
  set union — Git's 3-way merge handles non-overlapping set additions without
  conflict markers. Overlapping additions are idempotent.

The `APPEND` and `COLLECT` branch-per-peer strategy eliminates push conflicts
by design. `LAST_WRITE` with force-push-and-retry bounds conflict to two peers
contending for the same key; the retry window is small (fetch, detect conflict,
force-push) and bounded by the fetch interval.

**Conflict surfacing:** When Git's 3-way merge produces unresolvable conflict
markers (possible only for `LAST_WRITE` if HLC comparison fails, e.g. due to
corrupt metadata), `GitStore` does NOT write conflicted content to the
application-visible state:

- `get(key)` on a conflicted key throws `CollectionConflictException`
- `tryGet(key)` returns `Optional.empty()`
- `onConflict(key)` fires on all listeners
- The conflicted working-tree file is quarantined to `.conflicts/<key>` for
  human inspection

Consumers should override `CollectionListener.onConflict()` for `LAST_WRITE`
GitStore collections if they require deterministic write semantics. The
default no-op implementation silently ignores conflicts.

### Mesh notification bridge

When `GitStore` detects new commits (from fetch/pull), it needs to deliver the
changed content to FolderStore/KeyValueStore peers subscribed to the same
collection. `GitStore` has no direct gossip access — it is a `LocalStore`
implementation. The wiring is:

1. `ReplicatedCollection` calls `localStore.registerChangeListener(listener)`
   during collection setup.
2. `GitStore`, on each fetch/pull that produces new commits, calls the
   registered listener for each changed key/value pair (key = filename,
   value = file bytes).
3. `ReplicatedCollection` receives the callback, creates a signed
   `CollectionChange` with the full value bytes, and gossips it as a
   `"COLLECTION_CHANGE"` message to all subscribed peers.
4. FolderStore/KeyValueStore peers receive the full content via gossip and
   persist it to their local store.

This keeps `GitStore` gossip-free. The bridge protocol is the standard
`LocalStore.registerChangeListener` protocol — `GitStore` delivers bytes,
`ReplicatedCollection` handles the gossip. Self-replicating stores that have
no external changes (fully offline deployments) simply never call the listener.

**Coherence constraint:** FolderStore/KeyValueStore peers depend on GitStore
peers to publish Git-originated changes to the gossip mesh. If all GitStore
peers for a collection are offline when a human edits the Git repo (e.g., via
GitHub UI), gossip-backed peers will not see those changes until at least one
GitStore peer comes back online, fetches, and gossips the changes. This is a
deployment constraint, not a protocol gap: if a collection has strict freshness
requirements, all peers should use the same backend (all GitStore or all
gossip-backed).

### Dependencies

JGit (Eclipse, Apache 2.0 licensed, mature, embeddable). Lives in `p2p-git`
module.

### Git remote discovery

The Git remote URL is configured in the `GitStore` instance at construction:
`GitStore.repo(Path.of("/data/playbooks"), "https://github.com/org/playbooks")`.
Remote discovery is not dynamic — the remote URL must be known in advance and
configured per-peer. Each peer configures its own `GitStore` independently;
the mesh does not distribute Git remote URLs. This is by design: Git remotes
are infrastructure choices that differ across peers (some may use GitHub,
others a self-hosted relay-hosted bare repo), and embedding URLs in mesh
metadata would couple the collection protocol to Git hosting topology.

For deployments where the remote URL must be shared, teams should distribute
the URL via existing configuration management (environment variables, Kubernetes
ConfigMaps, etc.) outside the mesh.

### Limitations

- Needs a Git remote (GitHub, GitLab, relay-hosted bare repo) — not serverless
- Not suitable for high-frequency writes (commit + push overhead)
- LAST_WRITE concurrent push requires retry under contention (bounded by fetch
  interval; acceptable for low-frequency document edits)

### When to use Git

Teams that want human-readable diffs, familiar tooling, and already have Git
infrastructure. Compliance templates, shared playbooks, documentation —
things humans also read and edit.

---

## 6. Ledger Integration and Accountability

Collections with `audited(true)` (the default) automatically post `DATA`
domain `EventLogEntry` records to the event log on every write.

### What gets recorded

```java
EventLogEntry.create(
    previousHash,
    vectorClock,
    agentDid,
    hlcTimestamp,
    EventDomain.DATA,
    "COLLECTION_WRITE",    // or COLLECTION_DELETE
    payload,               // JSON: {collection, key, contentHash, changeType}
    signingKey
)
```

### What is NOT recorded

The actual content. The event log carries the content hash, not the bytes.
An auditor who wants to verify "did agent X really write this playbook?"
compares the hash in the event log against the content in the local store.
The event log stays lightweight; the data lives in the collection's
`LocalStore`.

### Hash contract

`CollectionChange.contentHash` and `EventLogEntry.payload.contentHash` are
identical for the same write: both are `SHA-256(CollectionChange.value)` —
the raw `byte[]` transmitted in the `CollectionChange`. Both records always
use SHA-256; there is no per-collection hash algorithm configuration.

**What the hash covers by semantic:**

| Semantic | `CollectionChange.value` contains | `contentHash` is hash of |
|----------|-----------------------------------|--------------------------|
| `LAST_WRITE` | Full value bytes | Full value (= projected state) |
| `APPEND` | GSet entry (single element being appended) | The appended element |
| `COLLECT` | OrSet delta (UUID-tagged add or remove) | The delta |

**Auditor verification by semantic:**

- **LAST_WRITE:** `sha256(localStore.read(key)) == contentHash` — the
  projected value IS the latest write, so the hash matches the stored value
  directly.
- **APPEND/COLLECT:** The auditor verifies "agent X submitted delta D" by
  matching `contentHash` against the `CollectionChange` that was gossiped.
  The auditor cannot verify against `localStore.read(key)` directly because
  the projected value incorporates multiple deltas from multiple agents. To
  verify the full projected state, the auditor replays all deltas for the key
  and confirms each against its event log entry.

### Accountability chain

1. Agent writes to collection → content hash of the delta computed
2. DATA event posted to event log → signed with agent's DID, hash-chained
3. Event gossips to all peers (event log replication, not collection
   replication)
4. Any peer can verify: for LAST_WRITE, content hash matches current value
   in local store; for APPEND/COLLECT, each delta's hash matches its event
   log entry (see "Hash contract" above for per-semantic verification)

### Durability requirement for audited collections

Audited collections must use a durable `LocalStore` (FolderStore, DatabaseStore,
or GitStore). The audit chain records content hashes; an auditor verifying "did
agent X write this playbook?" compares the hash in the event log against the
content in the local store. If the local store is ephemeral
(`KeyValueStore.inMemory()`), content is destroyed on restart, making the hash
reference in the event log unverifiable. Builder validation enforces this — see
§3 "Builder validation rules."

### GitStore attribution — writer DID encoding

DATA events for self-replicating stores are posted by **the writing peer only**
— the peer that called `put(key, value)` and committed to Git. When other
GitStore peers fetch and detect the same upstream commits, they do NOT post
additional DATA events. This prevents duplicate audit records when multiple
peers share the same Git remote.

**DID encoding convention:** Each peer encodes its DID in the git commit author
email field: `<agentDid>@qhorus-p2p`. When Peer B detects Peer A's commit
during fetch, it identifies the commit as authored by Peer A (via the author
email) and suppresses any DATA event posting — the DATA event was already
posted by Peer A at write time. Peer B's own DID never appears as the
`agentDid` for a write it did not make.

```java
String agentDid = gitCommit.authorEmail().replace("@qhorus-p2p", "");
boolean isOwnCommit = agentDid.equals(localPeerDid);
// only the original author posts the DATA event
```

**Crash-time audit gap:** Every audited GitStore write has a window between
local commit (step 3) and DATA event posting where a crash loses the
accountability record entirely — the commit exists in Git but no event log
entry is ever created. This window is in-process (typically sub-millisecond)
but nonzero, and it affects ALL audited GitStore collections, not just edge
cases. GitStore does not provide exactly-once DATA event posting across
crashes. For collections that require guaranteed audit trails, use
gossip-replicated `FolderStore` (where the DATA event is posted atomically
with the write, before gossip).

**Externally-authored commits:** When a human pushes directly to the Git remote
(e.g., via GitHub UI), the commit's author email does not match any mesh peer's
`<agentDid>@qhorus-p2p` convention. The detecting GitStore peer posts a DATA
event using **its own DID** as the entry-level `agentDid` (required for
signature verification and chain continuity — `EventLog.verify()` calls
`identityProvider.resolvePublicKey(entry.agentDid())`, which fails for
non-DID strings). The original author attribution goes in the event **payload**:

```json
{
  "collection": "compliance-templates",
  "key": "policy.yaml",
  "contentHash": "abc123...",
  "changeType": "PUT",
  "gitCommitHash": "def456...",
  "originalAuthor": "jane@example.com",
  "externalCommit": true
}
```

The `externalCommit: true` flag distinguishes "peer X detected an external
write" from "peer X authored this write." An auditor reading the event log
sees: entry signed by Peer B's DID (who detected it), payload says the actual
Git author was `jane@example.com`.

**Duplicate suppression for external commits:** Multiple GitStore peers may
detect the same external commit simultaneously and race to post a DATA event.
To prevent duplicate audit records: the GitStore peer with the
**lexicographically lowest DID** among all GitStore peers for this collection
is the designated poster for external commits. Other peers suppress. This is
deterministic — all peers agree on who posts without coordination, using the
subscriber list from the mesh control log. If the designated peer is offline,
the next-lowest DID peer posts after a configurable grace period (default:
one fetch interval, 30s).

The event includes the Git commit hash as well as the content hash — linking
the event log audit trail to Git's own history.

### audited(false)

No event log entries. The collection replicates data but leaves no audit
trail. Appropriate for session caches, ephemeral counters, or high-frequency
state where the overhead is not justified.

---

## 7. Module Layout

### New SPI interfaces (in `p2p-api`)

| Interface | Responsibility |
|-----------|---------------|
| `ReplicatedCollection<K,V>` | The collection agents interact with |
| `LocalStore<K,V>` | Where data lands locally |
| `CollectionEvent` | Transport-boundary type (no p2p-core dependencies) |
| `ReplicationStrategy` | How changes move between peers |
| `CollectionSerializer<K,V>` | Typed K,V ↔ byte[] conversion; String key for FolderStore paths |
| `CollectionListener<K,V>` | Reactive callbacks |
| `CollectionDescriptor` | Metadata — name, CollectionSemantic, audited flag |
| `CollectionSemantic` | Conflict resolution enum: LAST_WRITE, COLLECT, APPEND |
| `ChangeOrigin` | Enum: LOCAL, REMOTE, EXTERNAL — passed to `CollectionListener.onChanged` |
| `CollectionConflictException` | Thrown by `get()` when key is in an unresolvable conflict state |

### New types (in `p2p-core`)

| Type | Responsibility |
|------|---------------|
| `CollectionChange` | Full change record implementing `CollectionEvent`, with HLC and contentHash |
| `CollectionEnvelope` | Transport wrapper for `CollectionChange` over `"COLLECTION_CHANGE"` message type |
| `CrdtSidecarSerializer` | Canonical byte serialization for CRDT state — deterministic ordering for anti-entropy Merkle comparison |
| `MessageDispatcher` | Transport routing — dispatches `"GOSSIP_ENVELOPE"` to `GossipAdapter`, `"COLLECTION_CHANGE"` to collection registry |

### Renamed existing interfaces

| Old name | New name | Reason |
|----------|----------|--------|
| `StateReplicationStrategy` | `ChannelMergeStrategy` | Clarifies that this governs per-channel CRDT merge behavior (AppendReplication, LastWriteReplication), not network-level propagation |

`ConsistencyPolicy.strategyFor(ChannelSemantic)` return type changes from
`StateReplicationStrategy` to `ChannelMergeStrategy` accordingly. The existing
implementations (`AppendReplication`, `LastWriteReplication`,
`CollectReplication`, `BarrierReplication`, `EphemeralReplication`) are
unaffected — only the interface name changes.

### `ChannelMergeStrategy` vs `ReplicationStrategy` — relationship

These two SPIs serve different architectural layers and different domain types:

| | `ChannelMergeStrategy` (renamed from `StateReplicationStrategy`) | `ReplicationStrategy` (new, this spec) |
|---|---|---|
| **Layer** | Merge semantics | Network propagation |
| **Domain** | Channel events (event log entries) | Collection data (`CollectionChange` records) |
| **Purpose** | Tells the channel projection which CRDT merge function to apply when concurrent writes arrive | Physically moves collection data between peers |
| **Interface shape** | Currently `name()` stub — will gain merge methods when channel projections get P2P merge behavior | `propagate()`, `onReceived()`, `syncPeer()` |
| **Selection** | Per-channel via `ConsistencyPolicy.strategyFor(ChannelSemantic)` | Per-collection via builder `.replication(...)` |
| **Lives in** | `p2p-api` (interface), `p2p-core` (impls) | `p2p-api` (interface), `p2p-core` (`GossipReplicationStrategy` impl) |

Collections do not go through `ConsistencyPolicy` at all. The
`ConsistencyPolicy` → `ChannelMergeStrategy` pipeline is exclusively for
channels. Collections declare their `ReplicationStrategy` at construction
time and use `CollectionSemantic` for conflict resolution directly within
`ReplicatedCollection` — no intermediary policy mapper.

### New and changed modules

| Module | Change | Contents |
|--------|--------|----------|
| `p2p-api` | Extended | New SPI interfaces above |
| `p2p-core` | Extended | `GossipReplicationStrategy`, `FolderStore`, `KeyValueStore`, `CollectionChange`, collection-to-event-log bridge |
| `p2p-git` | **New** | `GitStore` (self-replicating LocalStore). Depends on JGit. Optional. |
| `p2p-quarkus` | Extended | CDI producers for collections, `@Observes` bridge for `CollectionListener`, config binding |
| `p2p-standalone` | Extended | Builder API for collections on `QhorusPeer` |

### Not in this phase

- `p2p-infinispan` — future, when strong-consistency use cases materialise
- `DatabaseStore` — future, needs JDBC/JPA integration in `p2p-quarkus`

### Dependency graph

```
p2p-api          ← SPI interfaces (pure Java)
  ↓
p2p-core         ← GossipReplication, FolderStore, KeyValueStore, bridge
  ↓
p2p-git          ← GitStore (optional, depends on JGit)
p2p-quarkus      ← CDI wiring, config
p2p-standalone   ← Builder API
```

Same layering as the existing P2P modules — framework-neutral core,
framework-specific wiring on top.

---

## 8. Integration Points and Open Questions

### Engine blackboard integration

Engine's existing blackboard model uses a database as its backing store. The
replicated collection SPI provides an alternative backend:
`BlackboardCollectionStore` (in engine, not qhorus) wraps a
`ReplicatedCollection` with `KeyValueStore` and gossip replication. Agents
write to the blackboard as before; the data replicates across the mesh
automatically. This is an engine-side integration — qhorus provides the
infrastructure, engine provides the blackboard semantics.

**Cross-repo dependency gap:** `BlackboardCollectionStore` in `casehub-engine`
would take a compile dependency on `casehub-qhorus-p2p-api`. This dependency
is not in the current qhorus dependency map and requires cross-repo
coordination. Two options: (a) accept the dependency and add it to the
dependency map explicitly, or (b) extract a narrower collection SPI (interface
only) into `casehub-platform-api` so engine can depend on the platform layer
rather than qhorus directly. Option (b) is architecturally cleaner if the
platform dependency ordering prohibits engine → qhorus. This decision requires
input from the engine repo owners. Tracked as GitHub issue #TBD (to be filed).

### Existing `LedgerSyncStrategy` SPI

The current `LedgerSyncStrategy` in `p2p-api` (currently a `name()` stub)
remains what it is — a strategy for syncing the **event log itself**
(torrent-style, Raft, full state transfer). It is **not** repurposed for
replicated collections. The two are separate concerns:
- `LedgerSyncStrategy` — how the event log syncs between peers
- `ReplicationStrategy` — how collection data syncs between peers

Both may use gossip transport, but they are independently configurable.

**`GitLedgerSync` as a `LedgerSyncStrategy` is intentionally not in scope
for this phase.** The foundation spec §13 listed three design questions
gated before Phase 7 (remote discovery, concurrent push, remote hosting)
specifically for a `GitLedgerSync` that would use Git as the event log's
sync mechanism. This spec does not implement that — it implements `GitStore`
as a `LocalStore` for collection content, which is a different architectural
role.

The user-facing motivation for issue #580 (playbooks and case libraries
backed by Git history) is fully served by `GitStore` on the collection layer:
documents are Git files, diffs are human-readable, history is preserved.
Using Git to sync the event log itself (which contains signed, Merkle-chained
coordination events, not human-readable content) would not add comparable
value and the three design questions remain unresolved. `GitLedgerSync` is
deferred — it can be revisited if a compelling use case emerges. GitHub issue
#TBD tracks the deferred design questions.

### Mesh control log extension

Collection metadata (name, semantic, audited flag) is registered in the mesh
control log alongside channel metadata. A `COLLECTION_CREATED` event (METADATA
domain) announces a new collection to the mesh, mirroring the
`CHANNEL_CREATED` pattern.

**What `COLLECTION_CREATED` locks in:** name, semantic, audited flag, and
serializer class name. Store type is **not** part of the `COLLECTION_CREATED`
event — it is per-peer configuration. All peers must agree on name, semantic,
and serializer (so byte[] encoding is compatible); each peer independently
chooses its own `LocalStore` and `ReplicationStrategy`.

**Payload format:** `COLLECTION_CREATED` uses a **versioned JSON payload** to
support forward-compatible evolution (the existing `CHANNEL_CREATED` uses an
unversioned `name|semantic` pipe-delimited format that cannot be extended
without breaking old peers; that issue is tracked separately in #584):

```json
{
  "v": 1,
  "name": "compliance-templates",
  "semantic": "APPEND",
  "serializerType": "canonical-json",
  "audited": true
}
```

Peers parse `COLLECTION_CREATED` payloads with lenient JSON — unknown fields are
ignored. Peers that encounter `v > 1` log a warning and apply best-effort
parsing using known fields. Breaking format changes (fields renamed or removed)
increment `v` and are gated by mesh-wide version negotiation (future).

**Concurrent create resolution:** Two peers may simultaneously post
`COLLECTION_CREATED` events for the same collection name without causal
ordering. Resolution rule: **HLC-first-wins**, identical to the
`CHANNEL_CREATED` protocol (foundation spec §4). The event with the lower HLC
timestamp is authoritative; the other is ignored. The winning event's semantic
applies to all peers. The losing peer adopts the winning semantic but retains
its own store type (store type is per-peer and unaffected by the conflict).
If both events have the same semantic, the concurrent create is harmless — the
lower-HLC event is canonical for the collection UUID only.

### Collection lifecycle

**Deletion:** A `COLLECTION_DELETED` event (METADATA domain) announces
collection removal. All peers that receive it: (a) stop accepting writes;
(b) unregister all listeners; (c) optionally purge `LocalStore` data
(configurable per-deployment, default: retain data, delete metadata only).
No remote cleanup is guaranteed in `GitStore` deployments — the Git remote
retains history by design.

**Semantic immutability:** A collection's semantic is fixed at creation, the
same constraint as channels. No `COLLECTION_SEMANTIC_CHANGED` event exists.
Changing semantic requires delete + re-create with the new semantic.

**Re-creation after deletion:** A new `COLLECTION_CREATED` for a previously
deleted name creates a fresh collection with a new UUID. Former subscribers
are not automatically inherited — they must explicitly subscribe to the new
collection. The old `LocalStore` data is not transferred.

### Issue retitling

#580 should be retitled from "P2P Phase 7: Git-backed ledger sync" to
"P2P Phase 7: Replicated shared state SPI" — reflecting the actual scope.

### Open questions (future phases, not blockers)

| Question | Affects |
|----------|---------|
| `DatabaseStore` schema — how are table schemas declared and versioned? | p2p-quarkus, engine integration |
| Binary delta encoding — when does delta beat full replacement? | GossipReplicationStrategy optimisation |
| Collection access control — who can write to a collection? | Governance, trust model |
| Cross-mesh collection sharing — can two meshes share a collection? | Federation |
| Mesh-level audit policy — override per-collection audited flag by naming pattern or sensitivity label | Governance (tracked: #583) |
| CHANNEL_CREATED payload versioning — existing pipe-delimited format needs versioning for future extensibility | Governance, mesh evolution (tracked: #584) |
| GitStore crash-time audit gap — every audited GitStore write has a window (between local commit and DATA event posting) where a crash loses the accountability record entirely; affects ALL audited GitStore collections, not just edge cases | Accountability, GitStore reliability |

---

## References

- Foundation spec: `docs/specs/p2p-foundation/2026-12-28-p2p-casehub-foundation-design.md` §4 (LedgerSyncStrategy), §9 (Phase 7), §13 (open design questions)
- Foundation decisions: `.notes/specs/p2p-foundation/decisions.md` (D1-D13)
- Phase 4 spec: `docs/specs/issue-578-p2p-quarkus-p2p-mode/2026-12-29-p2p-quarkus-mode-design.md`
- `p2p-api/src/main/java/.../replication/LedgerSyncStrategy.java` — existing SPI stub
- `p2p-api/src/main/java/.../replication/ConsistencyPolicy.java` — existing SPI
- `p2p-api/src/main/java/.../replication/StateReplicationStrategy.java` — existing SPI
- `p2p-core/src/main/java/.../log/EventLog.java` — event log with per-agent chains
- `p2p-core/src/main/java/.../log/EventLogEntry.java` — content-addressed, signed entries
- `p2p-core/src/main/java/.../sync/ChunkedSyncProtocol.java` — torrent-style sync
- `p2p-core/src/main/java/.../crdt/` — LwwRegister, PnCounter, OrSet, GSet
- `p2p-core/src/main/java/.../replication/SemanticReplicationPolicy.java` — semantic → CRDT mapping
- `api/src/main/java/.../channel/ChannelSemantic.java` — channel semantic enum
- Infinispan Merkle Tree Conflict Resolution (Oct 2026): https://infinispan.org/blog/2026/10/20/merkle-tree-conflict-resolution
- merkv (Rust CRDT + Merkle replicated KV store): https://github.com/vonmusl/merkv

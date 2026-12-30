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
| D2 | Conflict resolution | Reuse `ChannelSemantic` (LWW, COLLECT, APPEND) |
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
├── ChannelSemantic            — conflict resolution (LAST_WRITE, COLLECT, APPEND)
│
├── CollectionListener<K, V>   — reactive callbacks
│   ├── onChanged(key, value, origin)
│   ├── onConverged(key)       — all subscribers confirmed
│   └── onPeerSynced(peer)     — specific peer caught up
│
└── CollectionDescriptor       — name, semantic, audited flag, store/replication types
```

### SPI interfaces

```java
interface ReplicatedCollection<K, V> {
    void put(K key, V value);
    V get(K key);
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
}

interface ReplicationStrategy {
    void propagate(CollectionChange change);
    void onReceived(Consumer<CollectionChange> handler);
    void syncPeer(PeerInfo peer);
}

interface CollectionListener<K, V> {
    void onChanged(K key, V value, ChangeOrigin origin);
    default void onConverged(K key) {}
    default void onPeerSynced(PeerInfo peer) {}
}
```

### Builder API

```java
mesh.collection("playbooks")
    .semantic(LAST_WRITE)
    .store(FolderStore.at(Path.of("/data/playbooks")))
    .replication(GossipReplication.INSTANCE)
    .audited(true)
    .build();

mesh.collection("compliance-templates")
    .semantic(APPEND)
    .store(GitStore.repo(Path.of("/data/compliance"), "origin"))
    .audited(true)
    .build();

mesh.collection("config")
    .semantic(LAST_WRITE)
    .store(KeyValueStore.inMemory())
    .replication(GossipReplication.INSTANCE)
    .audited(false)
    .build();
```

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
representation (`byte[]`) is the same. Serialization happens at the
`ReplicatedCollection` boundary — the SPI interfaces use typed `<K, V>`
generics, while the transport and `CollectionChange` use `byte[]`. A
pluggable `CollectionSerializer<K, V>` handles the conversion.

---

## 4. Gossip Replication — the Default Strategy

`GossipReplicationStrategy` reuses existing p2p-core infrastructure. No new
transport — changes ride the same JGroups/libp2p gossip the event log uses.

### Change propagation

1. Agent writes to a collection via `put(key, value)`
2. The `LocalStore` persists locally
3. `GossipReplicationStrategy` wraps the change in a `GossipEnvelope`
   (existing type) and pushes to N random subscribers (fan-out, default 3)
4. Recipients verify, persist to their `LocalStore`, push to N more subscribers
5. Convergence in O(log n) rounds
6. Anti-entropy: periodic Merkle root comparison between subscribers catches
   missed changes

### Change representation

```java
record CollectionChange(
    String collectionName,
    String key,
    byte[] value,
    ChangeType type,          // PUT, DELETE
    HybridLogicalClock hlc,
    String agentDid,
    MerkleHash contentHash
) {}
```

### Sync for joining peers

When a peer subscribes to a collection for the first time, the existing
`ChunkedSyncProtocol` handles initial state transfer — Merkle tree comparison
to find what's missing, chunked download from multiple existing subscribers.

### Convergence notification

`onConverged(key)` requires knowing who's subscribed and tracking
acknowledgements. Each subscriber gossips an ack for received changes. When
the originating peer (or any peer with full subscription state) sees acks
from all subscribers, it fires `onConverged`. This is best-effort — network
partitions can delay or prevent convergence notification. The data still
converges via anti-entropy; the notification is advisory.

### Relationship to event log gossip

The same transport carries both event log entries and collection changes.
They are distinguished by envelope type — the gossip layer routes to
`EventLog` or `ReplicatedCollection` based on the envelope. No separate
transport setup needed.

### Subscription and selective replication

Agents call `mesh.subscribe("collection-name")` to begin receiving
replication for a collection. Subscription state is gossiped so the mesh
knows who wants what — gossip only targets subscribers. Unsubscribed data
does not arrive.

---

## 5. GitStore — Optional Self-Replicating Backend

`GitStore` is one of several `LocalStore` implementations. It is for teams
that already have Git infrastructure and want human-readable versioning for
document-oriented content. It is not serverless — it requires a Git remote.

The default path is Section 4: gossip-replicated `FolderStore` or
`KeyValueStore`, fully serverless, no external dependencies.

### Write path

1. Agent calls `put("template.yaml", content)`
2. `GitStore` writes the file to the working tree
3. Commits locally (auto-commit on each write, or batched via `flush()`)
4. Pushes to the configured remote
5. Fires `onChanged` to local listeners

### Read path (sync)

1. `GitStore` periodically fetches from the remote (configurable interval,
   default 30s)
2. On new commits: pulls, merges (fast-forward or strategy-based), updates
   local files
3. Fires `onChanged` for each changed file to local listeners
4. Posts DATA domain event to the event log if `audited(true)`

### Conflict resolution

Git's native merge handles most file conflicts. For true concurrent edits
to the same file:
- Text files: Git's 3-way merge, conflict markers written if unresolvable
- Binary files: LWW by HLC (latest commit timestamp wins)
- The collection's `ChannelSemantic` guides the fallback: LAST_WRITE →
  accept latest, APPEND → keep both versions

### Mesh notification bridge

When `GitStore` detects new commits (from fetch/pull), it gossips a
lightweight notification to the mesh: "collection X has new content, hash Y."
This lets non-subscribed peers know something changed without receiving the
data. Peers that are subscribed to the collection but use a different store
backend (e.g., `FolderStore` with gossip replication) would receive the
actual content via gossip, not via Git.

### Dependencies

JGit (Eclipse, Apache 2.0 licensed, mature, embeddable). Lives in `p2p-git`
module.

### Limitations

- Needs a Git remote (GitHub, GitLab, relay-hosted bare repo) — not serverless
- Push conflicts require retry or branch-per-peer strategy
- Not suitable for high-frequency writes (commit + push overhead)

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

### Accountability chain

1. Agent writes to collection → content hash computed
2. DATA event posted to event log → signed with agent's DID, hash-chained
3. Event gossips to all peers (event log replication, not collection
   replication)
4. Any peer can verify: content hash in the event log matches the content
   in the local store

### Self-replicating stores

`GitStore` posts accountability events when new commits are detected during
fetch/pull. The event includes the Git commit hash as well as the content
hash — linking the event log audit trail to Git's own history.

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
| `ReplicationStrategy` | How changes move between peers |
| `CollectionListener<K,V>` | Reactive callbacks |
| `CollectionDescriptor` | Metadata — name, semantic, audited flag |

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

### Existing `LedgerSyncStrategy` SPI

The current `LedgerSyncStrategy` in `p2p-api` (currently a `name()` stub)
remains what it is — a strategy for syncing the event log itself
(torrent-style, Raft, full state transfer). It is **not** repurposed for
replicated collections. The two are separate concerns:
- `LedgerSyncStrategy` — how the event log syncs between peers
- `ReplicationStrategy` — how collection data syncs between peers

Both may use gossip transport, but they are independently configurable.

### Mesh control log extension

Collection metadata (name, semantic, store type, subscriber list) is
registered in the mesh control log alongside channel metadata. A
`COLLECTION_CREATED` event (METADATA domain) announces a new collection to
the mesh, mirroring the existing `CHANNEL_CREATED` pattern.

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

# Wire CRDT Merge Path and Collection Integration — Design Specification

**Branch:** issue-591-crdt-merge-collection
**Date:** 2026-12-30
**Issue:** casehubio/qhorus#591
**Status:** Draft

---

## 1. Problem

The replicated collection infrastructure (#580) introduced collection
interfaces, local stores, CRDT sidecar serializer, gossip replication
strategy, and collection registry. These components work individually
and pass their unit tests, but are not wired together in the production
path. Seven specific gaps prevent collections from functioning as
replicated data structures across a P2P mesh.

## 2. Scope

**In scope (this issue):**
1. CRDT merge on remote receive
2. Ed25519 signature verification on incoming changes
3. `COLLECTION_CHANGE` dispatcher registration in QhorusPeer
4. Collection tracking and registry integration
5. `ChangeOrigin` correctness (REMOTE vs EXTERNAL)
6. `contentHash` verification for non-identity serializers

**Deferred:**
- Anti-entropy sync (`ChunkedSyncProtocol<CollectionSnapshotEntry>`) —
  requires snapshot building and sync request/response flow
- `CollectionConflictException` throwing — needs conflict detection policy
- `CollectionListener` lifecycle callbacks (`onConverged`, `onPeerSynced`,
  `onConflict`, `onPushFailed`) — depend on anti-entropy and conflict detection

## 3. Design

### 3.1 CRDT Merge in handleRemoteChange

**File:** `p2p-core/.../collection/ReplicatedCollectionImpl.java`

`handleRemoteChange()` currently deserializes the incoming
`CollectionEvent` and writes directly to the store. This loses CRDT
guarantees for COLLECT (OrSet) and APPEND (GSet) semantics.

**Change:** Before writing, read the current value from the store. If a
value exists, wrap both current and incoming in the appropriate CRDT
type, call `merge()`, and write the merged result.

Semantic-to-CRDT mapping:

| `CollectionSemantic` | CRDT type | Merge behaviour |
|---------------------|-----------|-----------------|
| `LAST_WRITE` | `LwwRegister<byte[]>` | Higher HLC wins; agentDid tiebreak |
| `COLLECT` | `OrSet<byte[]>` | Add-wins set union |
| `APPEND` | `GSet<byte[]>` | Grow-only set union |

The merge path uses `CrdtSidecarSerializer` to serialize/deserialize
CRDT state alongside the user value. The store holds the serialized CRDT
state (not the raw user value) so that merge metadata survives
read/write roundtrips.

For `LAST_WRITE`, this is a no-op change in behaviour — LWW merge picks
the latest timestamp, same as the current overwrite. For `COLLECT` and
`APPEND`, this is the fix: elements added by different peers are preserved
across merges.

A new private method `mergeAndWrite(K key, CollectionEvent event)` encapsulates
the read-merge-write cycle. It is synchronized on the key to prevent
concurrent merges from losing updates.

### 3.2 Signature Verification in GossipReplicationStrategy

**File:** `p2p-core/.../collection/GossipReplicationStrategy.java`

`handleIncoming()` currently verifies the content hash but not the
Ed25519 signature. An attacker can forge changes with valid content
hashes.

**Change:** Add `PeerIdentityProvider` to the constructor. After the
content hash check, verify the signature:

```java
byte[] signedPayload = change.signedPayload();
byte[] signature = change.signature();
PublicKey senderKey = identityProvider.resolvePublicKey(change.agentDid());
if (senderKey == null || !Ed25519Verify.verify(signedPayload, signature, senderKey)) {
    LOG.warning("Dropped change with invalid signature from " + change.agentDid());
    return;
}
```

If the sender's public key cannot be resolved (unknown DID), the change
is dropped. This is correct for a mesh where peers must have been seen
(via discovery) before their changes are accepted.

### 3.3 COLLECTION_CHANGE Dispatcher Registration

**File:** `p2p-standalone/.../QhorusPeer.java`

`QhorusPeer.start()` registers `GOSSIP_ENVELOPE` on the message
dispatcher but not `COLLECTION_CHANGE`. Incoming collection changes are
silently dropped as "Unknown message type."

**Change:** In `start()`, register a handler:

```java
messageDispatcher.register("COLLECTION_CHANGE", this::handleCollectionChange);
```

The handler extracts the collection name from the deserialized
`CollectionEnvelope`, looks up the collection's `GossipReplicationStrategy`
in the internal map, and delegates to its `handleIncoming()`.

### 3.4 Collection Tracking and Registry Integration

**File:** `p2p-standalone/.../QhorusPeer.java`, `p2p-core/.../collection/CollectionBuilder.java`

**Current state:** `collection()` returns a `CollectionBuilder` but built
collections are not tracked. `CollectionBuilder.build()` does not post
`COLLECTION_CREATED` events.

**Change:**

1. Add to QhorusPeer:
   - `Map<String, ReplicatedCollection<?,?>> collections`
   - `Map<String, GossipReplicationStrategy> collectionStrategies`

2. `CollectionBuilder` gains an optional `Consumer<BuiltCollectionRecord>`
   callback, where `BuiltCollectionRecord` is a package-private record
   carrying the built collection, its descriptor, and its
   `GossipReplicationStrategy` (if any).

3. `QhorusPeer.collection(name)` pre-seeds the builder with this callback.
   On `build()`:
   - The callback registers the collection and strategy in QhorusPeer's maps
   - Posts `COLLECTION_CREATED` to `CollectionRegistry` via the control log

4. `collectionRegistry.replayFrom(controlLog)` is called in `start()`,
   alongside the existing `channelRegistry.replayFrom(controlLog)`.

### 3.5 ChangeOrigin Correctness

**File:** `p2p-core/.../collection/ReplicatedCollectionImpl.java`

Self-replicating stores fire the store change listener with
`ChangeOrigin.EXTERNAL` for all non-local changes. Peer-authored commits
arriving via the store's own replication (e.g., git pull) should be
`REMOTE` when the author is a known mesh peer.

**Change:** The store change listener receives a `BiConsumer<K, V>`. To
distinguish REMOTE from EXTERNAL, `ReplicatedCollectionImpl` maintains a
`Set<String> knownPeerDids` populated from discovery events. When a store
change arrives, if the change metadata includes an author DID that is in
`knownPeerDids`, the origin is `REMOTE`; otherwise `EXTERNAL`.

For stores that do not expose author metadata (the `BiConsumer<K,V>`
signature has no author field), the origin remains `EXTERNAL`. This is
correct — the store is self-replicating from an external source. A future
enhancement can add an author-aware store listener interface.

### 3.6 contentHash Verification for Non-Identity Serializers

**File:** `p2p-core/.../collection/ReplicatedCollectionImpl.java`

The content hash is computed over the serialized byte form of the value.
On the write path, this is correct — `put()` serializes, hashes, then
propagates. On the receive path in `handleRemoteChange()`, the content
hash arrives with the `CollectionEvent` and is verified by
`GossipReplicationStrategy` against the envelope's payload bytes. This
is already correct — the hash is verified over the wire bytes before
deserialization. No change needed.

**Verification:** The content hash check in `GossipReplicationStrategy`
compares `computeContentHash(envelope.payload())` against
`change.contentHash()`. Since the payload bytes are the same bytes that
were hashed on the sender side, this is a valid integrity check
regardless of the serializer used.

## 4. Module Impact

| Module | Changes |
|--------|---------|
| `p2p-core` | `ReplicatedCollectionImpl` (CRDT merge, ChangeOrigin), `GossipReplicationStrategy` (signature verify), `CollectionBuilder` (registration callback) |
| `p2p-standalone` | `QhorusPeer` (dispatcher, tracking, registry replay) |

No new modules. No API changes. No Flyway migrations. No SPI changes.

## 5. Testing Strategy

Each wiring gap gets targeted tests:

1. **CRDT merge:** Two peers put different values for the same key with
   COLLECT semantic → merged result contains both values
2. **Signature verification:** Forge a change with wrong signature → dropped
3. **Dispatcher wiring:** Send COLLECTION_CHANGE via transport → arrives at
   correct collection
4. **Registry integration:** Build a collection via QhorusPeer → 
   COLLECTION_CREATED event in control log
5. **ChangeOrigin:** Remote peer change arrives via gossip → listener fires
   with REMOTE origin

Existing tests continue to pass — all changes are additive wiring.

## References

- `p2p-core/src/main/java/.../collection/ReplicatedCollectionImpl.java` — merge target
- `p2p-core/src/main/java/.../collection/CrdtSidecarSerializer.java` — CRDT state serialization
- `p2p-core/src/main/java/.../collection/GossipReplicationStrategy.java` — signature verification
- `p2p-core/src/main/java/.../collection/CollectionBuilder.java` — registration callback
- `p2p-core/src/main/java/.../mesh/CollectionRegistry.java` — registry integration
- `p2p-standalone/src/main/java/.../QhorusPeer.java` — dispatcher and tracking
- `p2p-core/src/main/java/.../crdt/LwwRegister.java`, `GSet.java`, `OrSet.java` — CRDT types
- GitHub #591

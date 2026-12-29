# PeerIdentityProvider ↔ InstanceActorIdProvider Bridge

**Issue:** #571
**Scale:** S / Complexity: Med

## Problem

Qhorus has two identity systems that serve different concerns:

- **PeerIdentityProvider** (`p2p-api`) — DID-based cryptographic identity for P2P mesh authentication. Produces `PeerIdentity(did, keyPair)`.
- **InstanceActorIdProvider** (`api`) — maps session-scoped instanceIds to persona-scoped actorIds for ledger entries. Default is a passthrough.

When a P2P agent dispatches a message, the sender identity is a DID (`did:key:z6Mk...`). When that message is recorded in the ledger via `LedgerWriteService`, the sender passes through `InstanceActorIdProvider.resolve()` to become an actorId. Without a bridge, the raw DID becomes the actorId — functional but loses the semantic link between mesh identity and ledger persona.

## Design

### PeerIdentityActorIdProvider

A CDI `@Alternative @Priority(1)` in `p2p-quarkus` implementing `InstanceActorIdProvider`. When `p2p-quarkus` is on the classpath, it replaces the default passthrough provider.

**Resolution logic in `resolve(instanceId)`:**

1. Check optional `P2PActorIdMapping` SPI — if present and returns a mapping, use it
2. If `instanceId` is a `did:key:` DID, derive deterministically: strip `did:key:` prefix, return `p2p:<suffix>`
3. Otherwise delegate unchanged (non-P2P instanceIds pass through)

### P2PActorIdMapping SPI

```java
package io.casehub.qhorus.p2p.quarkus.identity;

import java.util.Optional;

public interface P2PActorIdMapping {
    Optional<String> mapDid(String did);
}
```

Optional SPI — no default bean. Consuming apps provide an `@ApplicationScoped` implementation when they need persona-scoped mapping (e.g. `did:key:z6Mk...` → `analyst@v1`).

### CDI wiring

- `PeerIdentityActorIdProvider` is `@ApplicationScoped @Alternative @Priority(1)`
- Injects `PeerIdentity` for local peer DID awareness (not strictly needed for the resolution logic, but useful for future optimisation)
- Injects `Instance<P2PActorIdMapping>` for optional SPI lookup
- Overrides `DefaultInstanceActorIdProvider` via CDI alternative priority

### Deterministic derivation format

`did:key:z6MkhaXg...` → `p2p:z6MkhaXg...`

The `p2p:` prefix identifies ledger entries from P2P peers. The suffix is the full multicodec-encoded public key, preserving uniqueness and traceability back to the DID.

## Files

| File | Action |
|------|--------|
| `p2p-quarkus/.../identity/PeerIdentityActorIdProvider.java` | Create |
| `p2p-quarkus/.../identity/P2PActorIdMapping.java` | Create |
| `p2p-quarkus/.../identity/PeerIdentityActorIdProviderTest.java` | Create |

## Test cases

1. DID instanceId resolves to `p2p:<suffix>` — deterministic derivation
2. Non-DID instanceId passes through unchanged — backward compatibility
3. Custom P2PActorIdMapping overrides deterministic derivation — SPI hook
4. No custom mapping falls back to deterministic — default behavior
5. Null/empty instanceId returns unchanged — boundary

## References

- `api/src/main/java/io/casehub/qhorus/api/spi/InstanceActorIdProvider.java` — the SPI being bridged
- `p2p-api/src/main/java/io/casehub/qhorus/p2p/api/identity/PeerIdentityProvider.java` — P2P identity SPI
- `p2p-api/src/main/java/io/casehub/qhorus/p2p/api/identity/PeerIdentity.java` — DID + KeyPair record
- `runtime-core/.../ledger/DefaultInstanceActorIdProvider.java` — default passthrough being overridden
- `runtime/.../ledger/LedgerWriteService.java:113` — injection point that uses the provider
- `p2p-quarkus/.../cdi/QhorusPeerProducer.java` — existing P2P CDI wiring pattern

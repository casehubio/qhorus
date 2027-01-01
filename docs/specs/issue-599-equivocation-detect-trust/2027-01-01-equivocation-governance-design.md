# Equivocation Detection and Trust-Weighted Mesh Governance

**Issue:** #599
**Date:** 2027-01-01
**Status:** Design
**Depends on:** #584 (P2P Phase 8 — pseudonymous trust model)

---

## 1. Overview

Two extensions to the pseudonymous trust model:

1. **Equivocation detection** — detect when a DID publishes conflicting
   entries at the same Merkle chain position, store cryptographic proof,
   zero the DID's integrity, propagate the proof to all peers.

2. **Trust-weighted mesh governance** — a lightweight decision mechanism
   for mesh-wide actions (DID banning, channel policy changes, mesh
   federation) where each vote is weighted by the voter's network trust
   score.

Both features reinforce the trust model's core property: the event log
and the trust system are mutually reinforcing — the log provides
tamper-evident records for trust scoring, and trust provides the
enforcement mechanism for log integrity and mesh governance.

---

## 2. Equivocation Detection

### 2.1 The Problem

A DID can publish two different entries with the same `previousHash`
to different peers during a network partition. After partition heal,
peers receiving both entries have cryptographic proof of bad faith.

Currently, `EventLog.verifyChainContinuity` throws
`IllegalArgumentException` when `previousHash` doesn't match the last
entry in the agent's chain. All three gossip ingestion points
(`GossipAdapter.handleIncoming`, `AntiEntropyProtocol.applySyncResponse`,
`QhorusPeer.handleGossipEnvelope`) catch and discard the exception.
Equivocation evidence is silently lost.

### 2.2 EventLog API Change

`EventLog.append(EventLogEntry)` changes from void-or-throw to a typed
result:

```java
public record AppendResult(Status status, EventLogEntry entry,
                           EquivocationProof equivocationProof) {
    public enum Status {
        ACCEPTED,
        REJECTED,
        EQUIVOCATION_DETECTED
    }

    public static AppendResult accepted(EventLogEntry entry) {
        return new AppendResult(Status.ACCEPTED, entry, null);
    }

    public static AppendResult rejected(EventLogEntry entry) {
        return new AppendResult(Status.REJECTED, entry, null);
    }

    public static AppendResult equivocation(EventLogEntry entry,
                                            EquivocationProof proof) {
        return new AppendResult(Status.EQUIVOCATION_DETECTED, entry, proof);
    }
}
```

### 2.3 Fork Detection Logic

`verifyChainContinuity` gains a fork check. When a received entry's
`previousHash` matches an entry in the agent's chain but the next
entry in the chain has a different hash from the received entry:

```
Existing chain:  ... → E(n) → E(n+1) → ...
                         ↑
Received entry:  ... → E(n) → E'(n+1)   ← fork!

where E(n+1).hash ≠ E'(n+1).hash
  and E(n+1).previousHash == E'(n+1).previousHash == E(n).hash
```

Both `E(n+1)` and `E'(n+1)` are validly signed by the same DID.
This is unforgeable evidence of equivocation.

The detection walks the agent's chain looking for an entry whose hash
matches the received entry's `previousHash`. If found and the next
entry in the chain has a different hash, return
`EQUIVOCATION_DETECTED` with proof. If `previousHash` doesn't match
any entry in the chain, return `REJECTED` (broken chain, not
equivocation).

### 2.4 EquivocationProof

```java
public record EquivocationProof(
        String equivocatingDid,
        MerkleHash forkPoint,        // the shared previousHash
        EventLogEntry existingEntry, // already in the chain
        EventLogEntry conflictingEntry, // the fork
        String detectorDid           // who detected it
) {
    public boolean verify(PeerIdentityProvider identityProvider) {
        // 1. Same previousHash
        if (!existingEntry.previousHash().equals(
                conflictingEntry.previousHash())) return false;
        // 2. Different hashes
        if (existingEntry.hash().equals(
                conflictingEntry.hash())) return false;
        // 3. Same author
        if (!existingEntry.agentDid().equals(
                conflictingEntry.agentDid())) return false;
        // 4. Both signatures valid
        PublicKey pk = identityProvider.resolvePublicKey(
                equivocatingDid);
        return existingEntry.verify(pk)
                && conflictingEntry.verify(pk);
    }
}
```

### 2.5 Caller Updates

All gossip ingestion points switch from catch-and-discard to
structured handling:

```java
// GossipAdapter.handleIncoming (and equivalent sites)
AppendResult result = log.append(envelope.entry());
switch (result.status()) {
    case ACCEPTED -> { /* normal */ }
    case REJECTED -> { /* log warning, discard */ }
    case EQUIVOCATION_DETECTED -> {
        propagateEquivocationProof(result.equivocationProof());
    }
}
```

### 2.6 Proof Propagation

The detecting peer creates a METADATA event with eventType
`EQUIVOCATION_PROOF`. The payload is JSON:

```json
{
  "equivocatingDid": "did:key:z...",
  "forkPoint": "<hex>",
  "existingEntry": {
    "hash": "<hex>",
    "previousHash": "<hex>",
    "signature": "<base64>",
    "agentDid": "did:key:z..."
  },
  "conflictingEntry": {
    "hash": "<hex>",
    "previousHash": "<hex>",
    "signature": "<base64>",
    "agentDid": "did:key:z..."
  }
}
```

This event is appended to the detecting peer's own chain and
propagated via normal gossip. Any peer receiving it verifies the
proof independently before applying the trust penalty.

### 2.7 Trust Penalty

When `TrustProjection` processes an `EQUIVOCATION_PROOF` event:

1. Verify the proof cryptographically (§2.4)
2. If valid, condemn the equivocating DID's integrity dimension

`BetaReputation` gains a `condemn()` method:

```java
public void condemn() {
    s = 1_000_000;  // overwhelm any accumulated positive evidence
}
```

This drives `score()` to effectively zero:
`(r + 1) / (r + 1_000_002)` ≈ 0 for any realistic `r`.

The forgetting factor (λ=0.95) means `s` decays, but recovery
takes thousands of cycles — effectively permanent trust death.

### 2.8 Deduplication

Multiple peers may detect the same equivocation and each emit an
`EQUIVOCATION_PROOF` event. `TrustProjection` does not deduplicate —
`condemn()` is idempotent (setting `s = 1_000_000` on an already-
condemned DID has no additional effect). Multiple proofs for the same
equivocation are harmless and provide additional audit trail
redundancy.

### 2.9 Defense in Depth

Peers also detect equivocation locally when they receive both
conflicting entries via gossip. The `EventLog.append` fork check
catches this automatically. Explicit `EQUIVOCATION_PROOF`
propagation handles the case where the equivocating DID
deliberately partitions its conflicting entries across network
halves so no single peer sees both through gossip alone.

---

## 3. Trust-Weighted Mesh Governance

### 3.1 Purpose

Use the trust model as a lightweight consensus mechanism for
mesh-wide decisions. Each DID's vote is weighted by its network
trust score (EigenTrust-propagated). T4 anchor peers' votes count
more because they've earned it. No mining, no staking —
reputation-weighted governance.

### 3.2 Governable Decision Types

| Decision type | Risk | Default proposer tier | Default quorum | Default vote duration |
|---------------|------|-----------------------|----------------|----------------------|
| `CHANNEL_POLICY` | Moderate, reversible | T2+ | 0.5 | 24 hours |
| `DID_BAN` | High, hard to reverse | T3+ | 0.67 | 72 hours |
| `MESH_FEDERATION` | Structural, permanent | T4 | 0.75 | 168 hours (7 days) |

All thresholds configurable per mesh via `GovernanceConfig`.

### 3.3 Event Types

Two new METADATA event types with JSON payloads:

**GOVERNANCE_PROPOSE:**

```json
{
  "proposalId": "550e8400-e29b-41d4-a716-446655440000",
  "decisionType": "DID_BAN",
  "action": {
    "targetDid": "did:key:z..."
  },
  "quorumThreshold": 0.67,
  "voteDurationMs": 259200000,
  "expiryTimestamp": 1735900800000,
  "rationale": "Equivocation detected — cryptographic proof in event ..."
}
```

Action payloads are type-specific:

| Decision type | Action fields |
|---------------|---------------|
| `DID_BAN` | `targetDid` |
| `CHANNEL_POLICY` | `channelId`, `newTrustFloor` (double) |
| `MESH_FEDERATION` | `meshId`, `discountFactor` (double) |

**GOVERNANCE_VOTE:**

```json
{
  "proposalId": "550e8400-e29b-41d4-a716-446655440000",
  "vote": "FOR"
}
```

Vote values: `FOR`, `AGAINST`, `ABSTAIN`. Abstain counts toward
quorum participation but not toward the outcome.

The vote event does not carry the voter's trust score — that would
be self-reported and gameable. The projection looks up the voter's
network trust score at tally time.

A DID can change its vote by emitting another `GOVERNANCE_VOTE`
for the same proposalId. Last vote wins.

### 3.4 GovernanceProjection

```java
public class GovernanceProjection
        implements EventLogProjection<GovernanceState> {

    private final NetworkTrustProjection networkTrust;
    private final GovernanceConfig config;

    @Override
    public GovernanceState identity() {
        return new GovernanceState();
    }

    @Override
    public GovernanceState apply(GovernanceState state,
                                 EventLogEntry entry) {
        if (entry.domain() != EventDomain.METADATA) return state;
        switch (entry.eventType()) {
            case "GOVERNANCE_PROPOSE" ->
                applyProposal(state, entry);
            case "GOVERNANCE_VOTE" ->
                applyVote(state, entry);
        }
        return state;
    }
}
```

### 3.5 GovernanceState

Maintains:

- `Map<String, GovernanceProposal>` — active and resolved proposals
  indexed by proposalId
- Per-proposal: `Map<String, String>` — votes indexed by voter DID
  (last vote wins)

Exposes:

- `proposalStatus(proposalId)` → `ACTIVE | PASSED | FAILED | EXPIRED`
- `activeProposals()` → list of proposals with `ACTIVE` status
- `proposalResult(proposalId)` → `GovernanceTally` (weighted FOR,
  weighted AGAINST, weighted ABSTAIN, quorum met, participating
  trust fraction)

Status is computed on query, not stored — a proposal transitions
from ACTIVE to PASSED/FAILED/EXPIRED when tally conditions are
met or expiry is reached.

### 3.6 Vote Weighting and Quorum

When computing a tally, `GovernanceProjection` looks up each
voter's network trust score from the latest `InteractionGraph`
via `NetworkTrustProjection.computeGlobalTrust()`.

**Participation:** Sum of network trust scores of all DIDs that
voted (FOR + AGAINST + ABSTAIN).

**Quorum check:** `participation / totalMeshTrust >= quorumThreshold`

**Outcome (when quorum met):**
- `weightedFor > weightedAgainst` → PASSED
- `weightedAgainst >= weightedFor` → FAILED

**Expiry:** If `HybridLogicalClock.now() > expiryTimestamp` and
quorum not met → EXPIRED.

DIDs with zero network trust can vote but contribute zero weight.
Sybil clusters are naturally excluded — EigenTrust gives them
near-zero scores.

### 3.7 Proposal Validation

`GovernanceProjection` validates proposals on receipt:

1. Proposer's network trust tier meets minimum for the decision type
2. ProposalId is unique (duplicate proposals ignored)
3. ExpiryTimestamp is in the future
4. QuorumThreshold is within configured bounds for the decision type
5. Action payload contains required fields for the decision type

Invalid proposals are ignored (not stored in state).

### 3.8 Decision Enactment

Governance outcomes are advisory — the projection computes results,
consumers query and enforce locally. Same pattern as
`TrustProjection`/`P2PTrustPolicy`.

**DID banning:** `P2PTrustPolicy` checks `GovernanceState` for
passed `DID_BAN` proposals. Banned DIDs are excluded from command
routing. Their events are still accepted by the EventLog (the chain
is append-only), but no new work flows to them.

**Channel policy:** `P2PChannel` reads the governance-decided trust
floor: `max(configuredFloor, governanceFloor)`.

**Mesh federation:** Authorization gate only. The federation
protocol mechanics (trust credential exchange, discount factor
application) are a follow-up concern. The governance vote decides
*whether* to federate; the *how* is a separate design.

**Deterministic guarantee:** All peers processing the same event
log compute the same governance outcomes. Peers may temporarily
disagree before log convergence; gossip resolves this.

---

## 4. New Types

### 4.1 p2p-core

| Type | Purpose |
|------|---------|
| `AppendResult` | Typed return from `EventLog.append` — ACCEPTED, REJECTED, or EQUIVOCATION_DETECTED |
| `EquivocationProof` | Two conflicting entries as cryptographic evidence, with independent verification |

### 4.2 p2p-trust

| Type | Purpose |
|------|---------|
| `GovernanceProjection` | `EventLogProjection<GovernanceState>` — processes proposals and votes |
| `GovernanceState` | Proposals, votes, computed outcomes |
| `GovernanceProposal` | Deserialized proposal from JSON payload |
| `GovernanceVote` | Deserialized vote from JSON payload |
| `GovernanceDecisionType` | Enum: `DID_BAN`, `CHANNEL_POLICY`, `MESH_FEDERATION` |
| `GovernanceOutcome` | Enum: `ACTIVE`, `PASSED`, `FAILED`, `EXPIRED` |
| `GovernanceTally` | Vote tally: weighted FOR/AGAINST/ABSTAIN, quorum status |
| `GovernanceConfig` | Per-decision-type thresholds, durations, proposer tier requirements |

### 4.3 Modified Types

| Type | Module | Change |
|------|--------|--------|
| `EventLog` | p2p-core | `append` returns `AppendResult`; fork detection in `verifyChainContinuity` |
| `BetaReputation` | p2p-trust | New `condemn()` method |
| `TrustProjection` | p2p-trust | Handles `EQUIVOCATION_PROOF` event type |
| `GossipAdapter` | p2p-core | Checks `AppendResult`, propagates proof |
| `AntiEntropyProtocol` | p2p-core | Checks `AppendResult`, propagates proof |
| `QhorusPeer` | p2p-standalone | Checks `AppendResult`, propagates proof |

---

## 5. Non-Goals

- **Equivocation prevention** — detection + punishment, not prevention
  via consensus. The incentive structure (total trust destruction)
  makes equivocation irrational.
- **Federation protocol mechanics** — governance provides the
  authorization gate; the trust credential exchange protocol is a
  follow-up.
- **Governance proposal discussion/amendment** — proposals are
  immutable once submitted. A proposer can submit a new proposal
  if the original doesn't reflect the desired action.
- **Delegated voting** — a DID votes for itself only. Trust
  weighting already captures influence without explicit delegation.

---

## References

- `p2p-core/.../log/EventLog.java` — current chain verification
- `p2p-core/.../log/EventLogEntry.java` — entry record with hash, previousHash, signature
- `p2p-core/.../transport/GossipAdapter.java` — gossip ingestion (catch-and-discard)
- `p2p-core/.../sync/AntiEntropyProtocol.java` — anti-entropy sync (catch-and-discard)
- `p2p-standalone/.../QhorusPeer.java:293` — standalone gossip handling
- `p2p-trust/.../TrustProjection.java` — METADATA event handling
- `p2p-trust/.../BetaReputation.java` — Beta(r+1, s+1) reputation
- `p2p-trust/.../NetworkTrustProjection.java` — EigenTrust propagation
- `docs/guides/pseudonymous-trust-model.md` §4 (equivocation), §13 (governance)
- `.notes/specs/issue-584-tor-pseudonymous-transport/decisions.md` — D3 (trust computation), D4 (sybil resistance)
- EigenTrust (Kamvar et al., Stanford 2003)
- Beta Reputation System (Jøsang & Ismail 2002)

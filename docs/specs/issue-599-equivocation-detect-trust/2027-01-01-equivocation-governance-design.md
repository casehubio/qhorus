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

**Thread safety:** `append` acquires a per-agent `ReentrantLock` (keyed
by `agentDid`) that covers the chain-read, fork-check, and list-add
atomically. Cross-agent appends remain concurrent (different keys, no
contention). Without this lock, two threads delivering gossip entries
for the same agent simultaneously would produce a false
`EQUIVOCATION_DETECTED` for a legitimate race — the second thread reads
`E(n)` as the last entry, finds the first thread's `E(n+1)` already
appended, and misidentifies the continuation as a fork.

### 2.3 Fork Detection Logic

Each agent's chain is maintained as two parallel structures:

```java
record AgentChain(
    CopyOnWriteArrayList<EventLogEntry> entries,
    Map<MerkleHash, Integer> hashIndex,  // hash → position in entries
    ReentrantLock lock
) {}
```

`hashIndex` maps each appended entry's hash to its position. Both
structures are updated atomically within the per-agent lock. Fork
detection is O(1):

1. Acquire per-agent lock.
2. If `hashIndex.containsKey(entry.hash())` → `REJECTED` (duplicate,
   already in chain). Anti-entropy sync routinely delivers entries the
   recipient already has; this fast-path rejects them in O(1).
3. Look up `entry.previousHash()` in `hashIndex`.
   - Not found → `REJECTED` (broken chain, not equivocation).
   - Found at position `p` → check if position `p+1` exists.
     - `p+1` does not exist → this is the next sequential entry → `ACCEPTED`.
     - `p+1` exists with a different hash → fork:

```
Existing chain:  ... → E(n)[p] → E(n+1)[p+1] → ...
                                ↑
Received entry:  ... → E(n)[p] → E'(n+1)         ← fork!

where E(n+1).hash ≠ E'(n+1).hash
  and E(n+1).previousHash == E'(n+1).previousHash == E(n).hash
```

Both `E(n+1)` and `E'(n+1)` are validly signed by the same DID.
This is unforgeable evidence of equivocation. Return
`EQUIVOCATION_DETECTED` with proof.
4. If accepted, add `entry` to `entries` and `entry.hash()→size-1` to
   `hashIndex`, then release lock.

### 2.4 EquivocationProof

```java
public record EquivocationProof(
        String equivocatingDid,
        MerkleHash forkPoint,           // the shared previousHash
        EventLogEntry existingEntry,    // already in the chain
        EventLogEntry conflictingEntry  // the fork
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

`detectorDid` is not included. The detecting peer's identity is already
recorded by the event's `agentDid` field (the METADATA event is authored
and signed by the detecting peer). A separate field would be redundant
with the event structure and unused by `verify()`.

### 2.5 Caller Updates

**Gossip ingestion points** switch from catch-and-discard to
structured handling. Three sites:

```java
// GossipAdapter.handleIncoming
// AntiEntropyProtocol.applySyncResponse
// QhorusPeer.handleGossipEnvelope
AppendResult result = log.append(envelope.entry());
switch (result.status()) {
    case ACCEPTED -> { /* normal */ }
    case REJECTED -> { /* log warning, discard */ }
    case EQUIVOCATION_DETECTED -> {
        propagateEquivocationProof(result.equivocationProof());
    }
}
```

**Local-write sites** create entries with a correct sequential
`previousHash` and are always expected to return `ACCEPTED`. Five sites
need updating to handle the new return type:

| Site | Location | Handling |
|------|----------|----------|
| `P2PChannel.createAndAppend` | p2p-standalone, line 229 | Assert `ACCEPTED`; any other status is `IllegalStateException` |
| `QhorusPeer.appendControlEntry` | p2p-standalone, line 276 | Same |
| `ChannelRegistry.createChannel` | p2p-core, line 50 | Same |
| `CollectionRegistry.createCollection` | p2p-core, line 55 | Same |
| `ReplicatedCollectionImpl.postAuditEvent` | p2p-core, line 222 | Same |

Local-write sites compute `previousHash` from the chain immediately
before building the entry. With the per-agent lock from §2.3 covering
both the hash-read and the append, a local-write EQUIVOCATION_DETECTED
is impossible — it would require the same peer to have published two
conflicting entries for its own chain, which is a bug, not equivocation.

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
    "vectorClock": {"did:key:z...": 42},
    "agentDid": "did:key:z...",
    "timestamp": {"physicalMs": 1735900800000, "logicalCounter": 0},
    "domain": "COMMITMENT",
    "eventType": "FULFILLED",
    "payload": "commitment-id-123"
  },
  "conflictingEntry": {
    "hash": "<hex>",
    "previousHash": "<hex>",
    "signature": "<base64>",
    "vectorClock": {"did:key:z...": 42},
    "agentDid": "did:key:z...",
    "timestamp": {"physicalMs": 1735900801000, "logicalCounter": 0},
    "domain": "COMMITMENT",
    "eventType": "DELEGATED",
    "payload": "commitment-id-123|delegatee-did"
  }
}
```

Each embedded entry includes all 9 `EventLogEntry` fields. This
enables full independent verification: the receiver can recompute
the content-addressed hash from all fields
(`EventLogEntry.computeHash(...)`) and confirm it matches the stated
`hash` before checking the signature. Without the full fields,
verification is limited to "this DID signed hash X" without
confirming "hash X is the content-addressed hash of an actual event"
— a weaker guarantee. The payload is larger (D6 anticipated this:
"contains two full entries"), but equivocation is rare and the proof
is a one-time propagation.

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

`condemn()` is permanent. Equivocation is cryptographic proof of bad
faith — it cannot be a mistake. The default `BetaReputation` constructor
uses λ=1.0, so `applyDecayCycle()` is a no-op: `s` never decays. This
is the correct policy for equivocation. If a mesh configures λ<1.0
for normal reputation decay, `condemn()` must be exempted (e.g., by
capping `s ≥ 1_000_000` in the decay cycle). Note: `applyDecayCycle()`
is not currently scheduled in production; any future decay schedule
must preserve the permanent condemnation guarantee.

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
| `CHANNEL_POLICY` | `channelId`, `newTrustTier` (string: `"T0"`–`"T4"`) |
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
for the same proposalId. Last vote wins. For causally concurrent
re-votes (incomparable vector clocks — e.g., emitted during a network
partition), the one with the later HLC timestamp wins. This is the
same tiebreak `causalOrder()` already applies; `GovernanceProjection`
must implement the same rule: when applying a vote for a (proposalId,
voterDid) pair that already has a recorded vote, keep the entry with
the higher HLC timestamp.

### 3.4 GovernanceProjection

```java
public class GovernanceProjection
        implements EventLogProjection<GovernanceState> {

    private final NetworkTrustProjection networkTrust;
    private final TrustState trustState;   // event-log-derived; for proposer tier checks
    private final GovernanceConfig config;
    private final PeerIdentityProvider identityProvider; // for EQUIVOCATION_PROOF verification

    @Override
    public GovernanceState identity() {
        return new GovernanceState();
    }

    @Override
    public GovernanceState apply(GovernanceState state,
                                 EventLogEntry entry) {
        if (entry.domain() == EventDomain.METADATA) {
            switch (entry.eventType()) {
                case "GOVERNANCE_PROPOSE"  -> applyProposal(state, entry);
                case "GOVERNANCE_VOTE"     -> applyVote(state, entry);
                case "VOUCH"               -> applyVouch(state, entry);
                case "EQUIVOCATION_PROOF"  -> applyCondemnation(state, entry);
            }
        }
        return state;
    }
}
```

`GovernanceProjection` is registered as an `EventLog` listener (via
`EventLog.addListener`) in `QhorusPeer`, not invoked through
`EventLog.project()`. Live `GovernanceState` is maintained
incrementally — the same pattern as `TrustProjection`. `proposalStatus()`
queries are O(1) against the live state, not O(n) full-log replays.

`GovernanceProjection.apply()` also handles:
- `VOUCH` events — to maintain the `InteractionGraph` for vote
  weighting (§3.6)
- `EQUIVOCATION_PROOF` events — `applyCondemnation` deserializes the
  proof from the JSON payload and calls
  `EquivocationProof.verify(identityProvider)` (§2.4). Only if
  verification succeeds is the equivocating DID added to
  `GovernanceState.condemnedDids`. Invalid proofs are ignored. This
  mirrors `TrustProjection`'s handling (§2.7): both projections
  independently verify before acting. Without verification, a
  malicious DID could forge an `EQUIVOCATION_PROOF` event with
  invalid signatures to disenfranchise an innocent DID's governance
  votes — `EventLog.append()` would accept the event (it verifies
  event-level integrity, not payload semantics) while the forged
  proof would bypass the cryptographic check that protects against
  false accusations.

### 3.5 GovernanceState

Maintains:

- `Map<String, GovernanceProposal>` — active and resolved proposals
  indexed by proposalId
- Per-proposal: `Map<String, GovernanceVoteRecord>` — votes indexed
  by voter DID, where each record holds the vote value and the HLC
  timestamp (for concurrent re-vote tiebreaking per §3.3)
- Per-proposal: `GovernanceOutcome lockedOutcome` — null if ACTIVE,
  PASSED or FAILED once quorum is first achieved
- `Set<String> condemnedDids` — DIDs with verified equivocation
  proofs (§3.6)

Exposes:

- `proposalStatus(proposalId)` → `ACTIVE | PASSED | FAILED | EXPIRED`
- `activeProposals()` → list of proposals with `ACTIVE` status
- `proposalResult(proposalId)` → `GovernanceTally` (weighted FOR,
  weighted AGAINST, weighted ABSTAIN, quorum met, participating
  trust fraction)

**Proposal outcome locking:** A proposal locks (transitions to PASSED
or FAILED) the first time, in causal order, that accumulated votes
satisfy quorum and produce a weighted majority. Once locked, votes
applied to that proposal in `apply()` are stored (append-only for
audit) but do not change the locked outcome. `EXPIRED` is computed at
query time for proposals that have not locked and whose
`expiryTimestamp` has passed. This makes outcomes stable once achieved:
a PASSED proposal cannot later flip to FAILED as more AGAINST votes
arrive via gossip.

**Post-expiry vote filtering:** `applyVote()` compares the vote
event's HLC timestamp against the proposal's `expiryTimestamp`. Votes
with `entry.timestamp() > proposal.expiryTimestamp` are stored for
audit but excluded from the tally computation. Without this filter,
a partitioned peer's late-arriving vote could lock a proposal that
had functionally expired. This check is deterministic — both
timestamps are event-log data, not real-time clock readings. This is
distinct from expiry status (§3.7), which uses the current clock for
query-time display only.

### 3.6 Vote Weighting and Quorum

**InteractionGraph population:** The `InteractionGraph` for EigenTrust
is derived entirely from `VOUCH` events in the event log. Each
`VOUCH(voucherDid, voucheeDid, confidence)` adds
`graph.addInteraction(voucherDid, voucheeDid, confidence)`.
`GovernanceProjection.applyVouch()` updates the graph incrementally
as VOUCH events are processed — no external state required. The graph
is deterministic: same event log → same graph → same EigenTrust scores.

When computing a tally, `GovernanceProjection` calls
`networkTrust.computeGlobalTrust(interactionGraph)` using the graph
accumulated to that point. Votes are weighted by the resulting scores.

**Condemned DID exclusion:** Condemned DIDs (those in
`GovernanceState.condemnedDids`, populated when `EQUIVOCATION_PROOF`
events are processed) have their votes excluded from the tally
computation. Their votes are stored (append-only for audit) but carry
zero weight and do not count toward participation. This closes the
gap between equivocation detection and governance: a DID proven to
have acted in bad faith cannot influence mesh decisions.

**VOUCH-only graph and commitment-only fallback:** VOUCH events are
the primary source for the `InteractionGraph`. Vouching (Layer 4 in
the trust bootstrap model) creates the directed trust topology that
EigenTrust propagates. In a mesh with no VOUCH events, the
InteractionGraph is empty and `computeGlobalTrust()` returns an empty
map — all votes would have zero weight, making quorum unreachable.

When the InteractionGraph is empty, the tally falls back to
`TrustState`-derived scores: each voting DID's weight is its
`trustVector().minimum()`, normalized so all weights sum to 1.0. This
preserves trust-weighted governance (high-commitment DIDs vote with
more weight) but provides weaker sybil resistance than EigenTrust
(no topology-based isolation of collusion rings). Meshes requiring
strong sybil resistance in governance should encourage vouching.

**Self-voting on DID_BAN:** The target of a `DID_BAN` proposal may
vote. Trust weighting is the safeguard: a DID's vote is proportional
to its earned trust. If a DID has enough trust weight to block its
own ban single-handedly, the mesh trusts it enough that the ban may
be unjust. The 0.67 quorum threshold for DID_BAN ensures that even a
high-trust DID cannot unilaterally block a ban supported by
two-thirds of the mesh's trust weight. Prohibiting self-voting would
also create a griefing vector: file `DID_BAN` proposals to silence
high-trust DIDs on other active votes.

**Participation:** Sum of EigenTrust scores (or fallback scores) of
all non-condemned DIDs that voted (FOR + AGAINST + ABSTAIN) with
non-expired timestamps (§3.5).

**Quorum check:** `participation >= quorumThreshold`

`NetworkTrustProjection.computeGlobalTrust()` normalizes all scores
to sum to 1.0 (see normalization loop in the implementation). Therefore
`totalMeshTrust` = 1.0 always, and the formula simplifies to
`participation >= quorumThreshold` — where participation is already a
fraction of total network trust. (The TrustState fallback also
normalizes to 1.0.)

**Outcome (when quorum met):**
- `weightedFor > weightedAgainst` → PASSED
- `weightedAgainst >= weightedFor` → FAILED

(Outcome is applied at the locking moment per §3.5, not re-evaluated
on every query.)

DIDs with zero network trust can vote but contribute zero weight.
Sybil clusters are naturally excluded — EigenTrust gives them
near-zero scores in weakly-connected subgraphs.

### 3.7 Proposal Validation

`GovernanceProjection.apply()` validates proposals structurally at
apply time. Structural validity is time-independent and external-state-free:

1. ProposalId is unique (duplicate proposals ignored)
2. QuorumThreshold is within configured bounds for the decision type
3. Action payload contains required fields for the decision type

Structurally invalid proposals are not stored.

**Time-based and trust-based checks are computed at query time, not
apply time.** Apply-time checks on the current clock or current trust
scores break the determinism guarantee — two peers replaying the same
log at different times, or at different convergence states, would reach
different conclusions about which proposals to store.

- **Expiry:** A proposal is `EXPIRED` at query time if
  `HybridLogicalClock.now() > expiryTimestamp` and the proposal has not
  locked (§3.5). Historical proposals with past expiry timestamps are
  stored unconditionally; this is required for correct log replay by
  peers that sync after the vote duration has elapsed.

- **Proposer tier:** Checked at tally time against the proposer's tier
  derived from `TrustState` (which is event-log-derived, maintained by
  `TrustProjection`). If the proposer's tier does not meet the minimum
  for the decision type, `proposalResult()` annotates the tally as
  invalid. Using `TrustState`-derived tier (not EigenTrust scores) keeps
  the check deterministic: `TrustState` is a pure left-fold over the
  same event log, so all peers with the same log produce the same tier
  assessment.

### 3.8 Decision Enactment

Governance outcomes are advisory — the projection computes results,
consumers query and enforce locally. Same pattern as
`TrustProjection`/`P2PTrustPolicy`.

**GovernanceState wiring:** `GovernanceProjection` registers as an
`EventLog` listener in `QhorusPeer` alongside `TrustProjection`.
`P2PTrustPolicy` receives the live `GovernanceState` as a constructor
parameter:

```java
public P2PTrustPolicy(TrustState trustState, TrustTierConfig tierConfig,
                      TrustTier defaultFloor, GovernanceState governanceState)
```

`permits()` gains a governance check before the tier floor check:
if the obligor's DID appears in a locked PASSED `DID_BAN` proposal,
return `false`. `GovernanceState` is updated incrementally by the
listener — the check in `permits()` is O(1) (set lookup).

**DID banning:** `P2PTrustPolicy` checks `GovernanceState` for
locked PASSED `DID_BAN` proposals. Banned DIDs are excluded from
command routing. Their events are still accepted by the EventLog (the
chain is append-only), but no new work flows to them.

**Channel policy:** `P2PChannel` reads the governance-decided trust
floor: `max(configuredFloor, governanceFloor)`.

**Mesh federation:** Authorization gate only. The governance vote
decides *whether* to federate; the *how* (trust credential exchange,
discount factor application) is tracked in GitHub issue #602.

**Condemned DID governance proposals:** Condemnation of a DID for
equivocation does not retroactively invalidate proposals that DID
submitted. The proposal's content is evaluated on its merits. Other
voters can factor in the `EQUIVOCATION_PROOF` event when deciding
their votes — the proof appears in the same log, visible to all
participants before the vote window closes. Automatic invalidation
creates a perverse incentive: an adversary preparing to equivocate
could equivocate strategically to suppress a valid governance proposal.

**Deterministic guarantee:** All peers processing the same event log
compute the same governance outcomes because: (a) `GovernanceProjection`
is a pure left-fold over log events with no external state reads at
apply time; (b) the `InteractionGraph` for vote weighting is derived
from VOUCH events in the same log; (c) the `condemnedDids` set is
derived from `EQUIVOCATION_PROOF` events in the same log;
(d) post-expiry vote filtering uses event-log timestamps, not
real-time clocks; (e) proposal outcome locking (§3.5) is
causal-order-dependent — same events in same causal order → same
lock point. Peers temporarily disagree during convergence; once logs
converge, governance state is identical.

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
| `EventLog` | p2p-core | `append` returns `AppendResult`; per-agent lock + hashIndex; fork detection O(1) |
| `BetaReputation` | p2p-trust | New `condemn()` method (permanent, not decaying) |
| `TrustProjection` | p2p-trust | Handles `EQUIVOCATION_PROOF` event type; new `PeerIdentityProvider` constructor parameter for proof verification |
| `GossipAdapter` | p2p-core | Checks `AppendResult`, propagates proof |
| `AntiEntropyProtocol` | p2p-core | Checks `AppendResult`, propagates proof |
| `QhorusPeer` | p2p-standalone | Checks `AppendResult`, propagates proof; wires `GovernanceProjection` listener |
| `P2PTrustPolicy` | p2p-trust | New `GovernanceState` constructor parameter; DID ban check in `permits()` |
| `P2PChannel` | p2p-standalone | Reads governance trust floor |

---

## 5. Non-Goals

- **Equivocation prevention** — detection + punishment, not prevention
  via consensus. The incentive structure (total trust destruction)
  makes equivocation irrational.
- **Federation protocol mechanics** — governance provides the
  authorization gate; the trust credential exchange protocol is
  tracked in GitHub issue #602.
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

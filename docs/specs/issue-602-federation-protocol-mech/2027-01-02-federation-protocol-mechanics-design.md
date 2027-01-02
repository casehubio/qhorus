# Federation Protocol Mechanics — Design Spec

**Issue:** casehubio/qhorus#602
**Date:** 2027-01-02
**Status:** Draft
**Blocked by:** #599 (equivocation detection and trust-weighted mesh governance)

---

## 1. Problem

The governance vote for `MESH_FEDERATION` decides **whether** to federate
with another mesh. This spec defines **how**: the trust credential format,
the transport protocol for cross-mesh credential exchange, how the
discount factor scales incoming trust scores, how foreign DIDs bootstrap
trust, and how federation is cleanly revoked.

### Scope

In scope:

- Trust credential format and signing model
- Bilateral federation handshake protocol
- Discount factor application within EigenTrust
- Bootstrap trust for foreign DIDs
- Revocation with grace period and emergency suspension
- Federation topology constraints

Out of scope:

- Changes to the existing governance vote mechanism (#599)
- Transport-layer anonymity (Tor/I2P — covered by #585)
- A2A protocol integration (separate design)

---

## 2. Trust Boundary — Synthetic Anchor

Each federated mesh appears as a single **synthetic DID** in the local
mesh's `InteractionGraph`. The synthetic anchor:

- Has outgoing edges to foreign DIDs with weights derived from the
  federation credential
- Receives incoming edges from local T4 anchor peers (see §4)
- Does NOT have outgoing edges back to local DIDs

Foreign DIDs participate as **trust recipients, not assessors**. They
appear as nodes in the graph and receive global trust scores via
EigenTrust propagation, but they contribute no outgoing edges to local
DIDs. Trust flows one-directionally: local → anchor → foreign. This
prevents cross-mesh trust contamination — a compromised foreign DID
cannot redistribute or amplify trust from local nodes.

```
Local Mesh A                          Federated Mesh B
┌─────────────────────┐               ┌─────────────────┐
│  Local DID₁ ────┐   │               │                 │
│  Local DID₂ ────┼──→ Synthetic ──→ Foreign DID₁     │
│  Local DID₃ ────┘   │  Anchor B  ──→ Foreign DID₂     │
│  (T4 anchors)       │  (synth DID) → Foreign DID₃     │
└─────────────────────┘               └─────────────────┘
                    one-directional trust flow →
```

### Synthetic DID format

The synthetic anchor DID is deterministic from the federation:
`did:mesh:<meshId>` where `meshId` is the federated mesh's identifier
from the governance action payload. This ensures idempotency — the same
federation always produces the same synthetic DID.

---

## 3. Trust Credential Format

The federation credential is a hybrid document containing four layers:

### Layer 1: Composite EigenTrust scores

`Map<String, Double>` — the output of `NetworkTrustProjection
.computeGlobalTrust()` for each DID in mesh B. These become the edge
weights from the synthetic anchor to foreign DIDs in mesh A's
`InteractionGraph`.

The credential includes at most `maxForeignDids` entries, selected as
the top-K by EigenTrust score. Default: 500. Configurable via
`GovernanceConfig` (`MESH_FEDERATION` decision config; see §9). DIDs
below the cut-off receive zero trust in mesh A — not a purge event, just
absent from the edge set. On each credential push, the edge set from the
synthetic anchor is replaced with the incoming top-K. DIDs that drop off
the top-K lose their edges immediately on the next push.

### Layer 2: Per-DID trust vectors

`Map<String, TrustVector>` — four-dimensional trust vectors (integrity,
competence, reliability, availability) per DID. Stored alongside for
policy queries ("does this foreign DID meet my integrity threshold?")
but not directly fed into the graph.

### Layer 3: Mesh metadata

- `nodeCount` — number of DIDs in mesh B
- `totalTrustMass` — sum of all EigenTrust scores (normalization context)
- `timestamp` — when this credential was computed
- `validityWindowMs` — maximum staleness before credential is considered
  expired (default: 48 hours)

### Layer 4: Merkle chain head

The event log position this credential was computed from. Mesh A uses
this for staleness detection and can compare chain heads across
credential pushes to verify monotonic progress.

### Optional: Vouched new members

`vouchedNewMembers: List<VouchedDid>` — DIDs with T4-anchor-signed
bootstrap seeds for new members who haven't yet built sufficient Beta
reputation. See §6 for the bootstrap mechanism.

### Signing model

Credentials are multi-signed by mesh B's T4 anchor peers. A credential
is valid when signed by ≥2 T4 anchors (threshold configurable via
`GovernanceConfig`). Mesh A verifies signatures using the anchor public
keys received during the federation handshake (§5).

The threshold of 2 assumes no Byzantine fault among T4 anchors. For
higher-assurance deployments where Byzantine failure of individual T4
anchors is a concern, set the threshold to 2f+1 where f is the maximum
tolerable Byzantine anchor count. The default of 2 is appropriate when
T4 status itself is a meaningful trustworthiness gate — a T4 anchor has
demonstrated sustained positive interactions within its own mesh, making
coordinated Byzantine failure expensive to sustain.

### Privacy properties

- Composite scores reveal each DID's relative standing but not who
  interacted with whom (no topology leakage)
- Trust vectors add dimensional information without revealing the
  underlying events
- Mesh metadata reveals aggregate statistics only

### Split audit trail

Cross-mesh commitments produce a split ledger: mesh A records the
COMMAND and the received DONE; mesh B records its member's FULFILLED
event. Neither mesh has the other's entries. This is intentional —
federation establishes bilateral trust, not shared ledger ownership.
Under compliance obligations (EU AI Act C50), a complete cross-mesh
audit requires access to both meshes' ledgers.

### Credential expiry

When a credential's `validityWindowMs` elapses without a replacement
push:

1. The federation graph construction step (§9) **skips edge building**
   for federations whose credential has expired — equivalent to
   `discountFactor = 0` for trust computation purposes. The anchor
   node is retained in `FederationState` but contributes no edges.
2. The federation reads as **degraded** — a computed status derived at
   read time from the stored credential timestamp + `validityWindowMs`,
   not a state machine transition. The state machine remains at
   `ACTIVE`. This is consistent with how
   `GovernanceState.proposalStatus()` computes `EXPIRED` from
   `expiryTimestamp` without a separate event.
3. If the credential is not refreshed within a further configurable
   `gracePeriodAfterExpiryMs` (default: 7 days, same as standard
   revocation), the federation is auto-revoked: synthetic anchor and
   foreign-only DIDs purged via `removeNode()`, state transitions to
   `REVOKED`.
4. When a fresh credential arrives within the grace period, the
   graph construction step resumes building edges and the effective
   status returns to non-degraded.

This handles the common case of mesh B being temporarily unreachable
without triggering a full revocation.

---

## 4. Discount Factor Application

### The problem with naive approaches

`InteractionGraph.addInteraction()` uses `merge(to, localTrust,
Double::sum)` — weights accumulate per (from, to) pair. A T4 anchor
with 200 fulfilled commitments across 50 counterparties has total
outgoing weight W ≈ 200. A naive `addInteraction(t4, anchor, 0.3)`
yields `0.3/200.3 ≈ 0.15%` of trust flow after row-normalization —
practically inert.

### W-scaled anchor seeding

Local T4 anchor peers each add an outgoing edge to the synthetic
anchor with weight scaled to their existing outgoing weight:

```
W = totalOutgoingWeight(t4AnchorDid)
if W == 0: skip this anchor (see W=0 handling below)
addInteraction(t4AnchorDid, syntheticAnchorDid, discountFactor × W)
```

After `normalizedMatrix()` row-normalization, the synthetic anchor
receives exactly `discountFactor / (1 + discountFactor)` of each T4
anchor's trust flow, regardless of the anchor's interaction history.

**W = 0 handling.** A T4 anchor peer that achieved T4 status exclusively
through ATTEST, VOUCH, or CAPABILITY_PROOF events (which update
`TrustState` Beta dimensions but add no `InteractionGraph` edges) will
have `W = 0`. Such anchors are **excluded from seeding** — adding a
zero-weight edge contributes nothing meaningful. If all T4 anchor peers
in the mesh have `W = 0`, fall back to uniform seeding: treat each as
`W = 1.0`. This fallback is logged as a warning. The `MESH_FEDERATION`
proposal validator must check that at least K (default: 1, configurable)
T4 anchors have `W > 0` before allowing federation activation, since
zero-W anchors as the sole seeding source defeats the W-scaling intent.

### Trust flow and seed distribution

The anchor then distributes received trust to foreign DIDs proportional
to their normalized credential scores. A foreign DID X's trust in
mesh A:

```
t(X) ≈ t(anchor) × (score_B(X) / Σ score_B(all foreign DIDs))
```

Where `t(anchor)` is the anchor's computed global trust — a monotonically
increasing function of `discountFactor`, bounded by the T4 anchors'
aggregate global trust × `discountFactor / (1 + discountFactor)`.

`NetworkTrustProjection.computeGlobalTrust()` **must** be called with
`seedPeers = local T4 anchor DIDs` (the non-empty overload). This
concentrates the ALPHA teleportation mass on local T4 anchors, starving
foreign DIDs of any direct seed probability. With the default `ALPHA =
0.15`, each foreign DID's teleportation probability is exactly 0. Without
this constraint, uniform seeding would give each of N foreign DIDs an
`ALPHA/n` teleportation share that bypasses the anchor path entirely,
undermining the discount factor's effectiveness.

### Required API addition

`InteractionGraph` gains a `totalOutgoingWeight(String did)` method:

```java
public double totalOutgoingWeight(String did) {
    return edges.getOrDefault(did, Map.of()).values().stream()
                .mapToDouble(Double::doubleValue).sum();
}
```

The federation edge weight is computed at injection time, before
`normalizedMatrix()` is called.

### Multi-federation dilution

When mesh A has N active federations, each anchor pulls from the trust
probability distribution. With W-scaled edges, each T4 anchor adds
`discountFactor_i × W` for each federation i. After normalization, each
federation anchor receives:

```
discountFactor_i / (1 + Σ discountFactor_j)
```

Multi-federation is self-regulating: as K grows, each anchor's share
shrinks. **Hard protocol limit:** the sum of all active discount factors
must not exceed 0.5. This is enforced by the `MESH_FEDERATION` proposal
validator in `GovernanceConfig`: a proposal whose `discountFactor` would
push `Σ discountFactor_i > 0.5` (summing over all currently `ACTIVE`
federations) is rejected before the governance vote proceeds. Without
this guard, a mesh can governance-vote itself into a state where
federation trust exceeds local trust, degrading local EigenTrust
convergence properties.

---

## 5. Transport Protocol — Bilateral Handshake

Federation is bilateral — both meshes must consent via independent
governance votes.

### Handshake state machine

```
PENDING_OWN_VOTE ─→ OFFER_SENT ─→ ACTIVE ─→ REVOKING ─→ REVOKED
       │                │              │
       ↓                ↓              ↓
  VOTE_FAILED      DECLINED      EMERGENCY_SUSPENDED
  (terminal)       (terminal)         │         │
                                      ↓         ↓
                                 REVOKING    ACTIVE
                              (ratified)  (rejected)
```

| State | Description |
|-------|-------------|
| `PENDING_OWN_VOTE` | Mesh A's `MESH_FEDERATION` governance vote in progress |
| `OFFER_SENT` | Vote passed; federation offer transmitted to mesh B |
| `ACTIVE` | Both votes passed; credential exchange in progress |
| `REVOKING` | Revocation vote passed; discount factor zeroed; grace period active |
| `REVOKED` | Revocation complete; anchor and foreign DIDs removed |
| `VOTE_FAILED` | Mesh A's own governance vote failed or expired (terminal) |
| `DECLINED` | Mesh B rejected the offer (terminal) |
| `EMERGENCY_SUSPENDED` | T4 anchor invoked emergency suspension; ratification vote in progress |

`PENDING_OWN_VOTE → VOTE_FAILED` transition fires when the local
`MESH_FEDERATION` governance vote reaches `FAILED` or `EXPIRED` outcome
(see `GovernanceOutcome`). This is a terminal state — the federation
initiative is abandoned. A new governance proposal may be submitted to
restart.

### Federation offer

After mesh A's governance vote passes, T4 anchors sign a federation
offer containing:

- Mesh A's `meshId`
- Anchor DIDs and Ed25519 public keys
- The approved discount factor
- `GovernanceProposal.expiryTimestamp` — offer validity window

The offer contains **no transport addresses** (protocol compliance with
`p2p-no-network-identity-leak`).

### Offer delivery

Two delivery paths:

**Via shared peer:** If a DID participates in both meshes, it can broker
the offer. The shared peer publishes a `CROSS_MESH_VOUCH` entry in its
own event log, attesting that the offer signers hold T4 standing in
mesh A. Mesh B peers verify the attestation through the shared peer's
existing bilateral trust.

This path is **trust-based, not proof-based.** Mesh B cannot
independently verify Mesh A's event log or trust computation. Mesh B
relies on the shared peer's integrity — which is backed by the shared
peer's T4 standing in Mesh B and the reputational cost of false
attestation. Multiple independent shared peers may each publish a
`CROSS_MESH_VOUCH`; this corroborates the offer but does not substitute
for Mesh B's own governance vote.

The vouches are advisory signals informing Mesh B's governance vote. The
governance vote — requiring T4-proposer and 75% trust-weighted quorum —
is the actual security gate. A shared peer with T4 standing in Mesh B
who falsely attests pays an integrity penalty via
`BetaReputation.recordNegative()` on rejection (same as vouch abuse).
The attack surface is a compromised shared peer; the mitigation is the
out-of-band delivery path where parties can verify anchor public keys
through a pre-established channel.

**Via out-of-band:** The offer is a self-contained signed document that
can travel over any channel (HTTP, email, QR code). The parties must
establish a prior shared secret or use a pre-known anchor public key
(pinned at governance time). This path provides cryptographic
verification of anchor identity independent of any third-party trust.

For high-security federation, out-of-band delivery is the recommended
path. Shared-peer delivery is a convenience for meshes that already
share members.

### Acceptance

Mesh B submits the offer as a `MESH_FEDERATION` proposal in its own
governance. If passed, mesh B sends back a federation acceptance
credential with its own anchor DIDs, public keys, and discount factor.

### Edge cases

- Mesh B vote fails: sends `FEDERATION_DECLINED`. Mesh A reverts to
  `DECLINED`.
- Offer expires before mesh B responds: offer is void. Both sides may
  re-initiate.
- Mesh A's proposal expires mid-vote in mesh B: mesh A notifies mesh B
  of expiry. Mesh B aborts its vote.

### FederationProvider SPI

```java
interface FederationProvider {
    void start(PeerIdentity localAnchor, FederationMessageHandler handler);
    void sendMessage(AnchorEndpoint remoteAnchor, FederationMessage message);
    void stop();
}

record FederationMessage(FederationMessageType type, byte[] payload,
                         String senderDid, byte[][] signatures) {}

enum FederationMessageType {
    CREDENTIAL, OFFER, DECLINED, REVOKED, SUSPEND, SUSPENSION_LIFTED
}

@FunctionalInterface
interface FederationMessageHandler {
    void onMessageReceived(FederationMessage message);
}
```

`FederationProvider` sits alongside `TransportProvider` (intra-mesh) for
inter-mesh communication. It manages anchor-to-anchor libp2p streams.
Wired into `QhorusPeer` via `QhorusPeer.builder().federationProvider(...)`.

The SPI follows the same type-discriminated pattern as `TransportProvider`,
which uses `TransportMessage(String type, byte[] payload, String senderDid)`.
`FederationMessage` carries a typed discriminator instead of a string for
compile-time safety, plus multi-signature verification data (`signatures`).

### Federation message receive flow

When a `FederationMessageHandler.onMessageReceived()` is invoked:

1. The receiving anchor peer validates the signatures against the stored
   remote anchor public keys in `FederationState`.
2. If valid, the handler writes a corresponding METADATA event to the
   mesh control log (mapping from `FederationMessageType` to event type:
   `CREDENTIAL` → `FEDERATION_CREDENTIAL`, `DECLINED` →
   `FEDERATION_DECLINED`, `REVOKED` → `FEDERATION_REVOKED`, `SUSPEND` →
   `EMERGENCY_SUSPEND`, `SUSPENSION_LIFTED` → `SUSPENSION_LIFTED`).
3. The control log entry is gossiped to all local peers via the existing
   intra-mesh gossip layer.
4. `FederationProjection` processes the event during log replay,
   performing the state transition documented in the projection event
   table (§9).

This mirrors the existing intra-mesh flow: `QhorusPeer
.handleGossipEnvelope()` writes to channel logs, which projections then
replay. For federation, the target is the control log instead.

#### AnchorEndpoint

`AnchorEndpoint` encapsulates the routing address for a remote anchor:

```java
record AnchorEndpoint(String anchorDid, byte[] ed25519PublicKey) {}
```

The Ed25519 public key from the federation offer is used to derive the
libp2p PeerId (Ed25519 keys map directly to libp2p PeerIds). The libp2p
`FederationProvider` implementation resolves the PeerId to a network
multiaddr via the DHT (`kademlia.findPeer(peerId)`) and establishes a
direct libp2p stream. No transport addresses appear in the federation
offer or credential — peer resolution happens at connection time via the
DHT, satisfying `p2p-no-network-identity-leak`.

### Material change threshold

Credential push is triggered when mesh B's trust state crosses any of:

- Any DID crossing a trust tier boundary
- Overall trust mass change > `massChangeFraction` from last-pushed
  state (default: 0.05, i.e. 5%)
- A new DID appearing in the top-`topRankThreshold` by global trust
  score (default: 50)
- `minPushIntervalMs` elapsed regardless of change (default: 86400000,
  i.e. 24h)

These four parameters form the `FederationCredentialPushConfig` record
added to `GovernanceConfig` under `MESH_FEDERATION` (see §9 for schema).
The minimum push interval prevents credential push amplification attacks.

---

## 6. Bootstrap Trust

Bootstrap trust for foreign DIDs falls out of the synthetic anchor
design — no separate mechanism is needed.

### Standard bootstrap

A foreign DID X's trust in mesh A is determined by:

1. The governance-approved discount factor (→ anchor trust weight)
2. Mesh B's EigenTrust assessment of X (→ edge weight from anchor to X)
3. EigenTrust propagation through the anchor

A DID present in both meshes has two trust paths (local + federated).
EigenTrust converges on the combined signal naturally.

### Cross-mesh vouch for new members

Foreign DIDs with no score in mesh B's credential get zero trust in
mesh A — correct for truly unknown DIDs. But new members of mesh B with
near-zero Beta reputation face a catch-22: zero trust in mesh A means no
access to work, but accessing work is required to earn local trust.

Resolution: the federation credential may optionally include a
`vouchedNewMembers` list. T4 anchors in mesh B sign bootstrap seeds for
specific new members, staking their integrity dimension on the vouch.

A vouched new member receives T1-floor trust in mesh A via
`BetaReputation.recordPositive(seed)` — identical to within-mesh vouch
processing (`TrustProjection.applyVouch()`). The vouch decays via the
existing λ-based mechanism (`BetaReputation.applyDecayCycle()`: both `r`
and `s` are multiplied by λ — `r *= lambda; s *= lambda` — consistent
with Jøsang 2002; the net effect is decay of both accumulated positive
and negative evidence). At λ=0.95 default (1 cycle/day), evidence decays
to ~5% of initial value after 60 days.

If the vouched member does not engage locally, their trust asymptotically
returns to the Beta(1,1) prior (0.5). The vouch is an accelerant, not a
permanent floor.

---

## 7. Revocation

### Standard revocation

A new `MESH_FEDERATION` governance vote with `{"action": "revoke",
"federationId": "..."}` in the action payload. Same `GovernanceDecisionType`,
same quorum (75%), same minimum proposer tier (T4).

**Timeline:**

1. Revocation vote passes → discount factor zeroed **immediately**
2. Mesh A sends a `FEDERATION_REVOKED` notification to all known remote
   anchors of the revoked federation (see "Bilateral revocation
   notification" below)
3. Grace period begins (configurable, default 7 days) → in-flight
   commitments can complete; no new trust accrues (anchor weight = 0)
4. Grace period ends → synthetic anchor removed from `InteractionGraph`,
   foreign-only DIDs purged, credentials archived for audit
5. Federation state transitions to `REVOKED`

### Bilateral revocation notification

When Mesh A's revocation vote passes, Mesh A's anchor peers send a
`FEDERATION_REVOKED` message to each of Mesh B's known anchor
`AnchorEndpoint`s via `FederationProvider`. The message contains:

- `federationId` — identifies which federation is being revoked
- Mesh A governance proposal reference (for audit)
- Signatures from ≥2 T4 anchors (same threshold as credential signing)

On receipt, Mesh B's `FederationProjection` processes the notification:
- Transitions Mesh B's `FederationState` to `REVOKING`
- Zeros Mesh B's local discount factor for Mesh A
- Begins Mesh B's own grace period (independent duration)

Mesh B does not require its own governance vote to begin revoking — a
valid signed `FEDERATION_REVOKED` from the remote mesh is sufficient to
trigger the `REVOKING` transition. This mirrors how `FEDERATION_DECLINED`
terminates the handshake without a vote on the receiving side.

### Simultaneous bilateral revocation

If Mesh A and Mesh B independently vote to revoke the same federation:

- Both enter `REVOKING` and zero their discount factors independently
- Both receive `FEDERATION_REVOKED` notifications from the other side
  (both are already `REVOKING` — receiving a notification while
  `REVOKING` is a no-op)
- Both run independent grace periods; the federation is fully revoked
  when each mesh's own grace period expires

Grace periods are intentionally independent. A mesh in grace period may
still complete in-flight cross-mesh commitments if the remote mesh's
anchor is reachable. The foreign DID purge is local anyway — each mesh
manages its own `InteractionGraph`. Asymmetric timing is acceptable: a
mesh that completes its grace period first simply purges foreign DIDs and
transitions to `REVOKED`. If the other side sends a credential push
during the first mesh's grace period, it is accepted; after `REVOKED`, it
is rejected.

### Foreign-only DID identification

`InteractionGraph` stores edges without provenance. To identify
foreign-only DIDs for purging, `QhorusPeer` maintains two auxiliary
registries:

- `federatedDids: Set<String>` — DIDs introduced via federation
  credentials; updated on each credential push
- `locallyActiveDids: Set<String>` — DIDs appearing as actors in local
  event log entries; updated by `TrustProjection`

Foreign-only at purge time = `federatedDids - locallyActiveDids`. DIDs
in both sets (dual-mesh) retain their trust from local interactions.

### Emergency suspension

For active security incidents (mesh B compromised, malicious foreign
DIDs), any T4 anchor peer may call `emergencySuspend(federationId)`:

1. The triggering anchor writes an `EMERGENCY_SUSPEND` metadata event to
   the mesh control log. This is gossiped to all local peers via the
   existing intra-mesh gossip layer.
2. On receiving `EMERGENCY_SUSPEND`, each local peer verifies the event
   author holds T4 standing (using the current `NetworkTrustProjection`
   output). If T4-verified, the peer zeros its local discount factor for
   the named federation and transitions to `EMERGENCY_SUSPENDED`.
3. The triggering anchor initiates a fast-track ratification vote
   (`MESH_FEDERATION` governance proposal with `{"action":
   "ratify-suspension", "federationId": "..."}`, 24h duration, T4-majority
   threshold).
4. Suspension is simultaneously broadcast to Mesh B's anchor peers via
   `FederationProvider` using a signed `EMERGENCY_SUSPEND` message (same
   threshold as credential signing). Mesh B honors the suspension
   (zeroing its own discount factor) pending the outcome of Mesh A's
   ratification vote.

The ratification vote either:
- **Confirms:** begins normal grace period and revocation flow. Mesh A
  sends `FEDERATION_REVOKED` to Mesh B (same as standard revocation).
- **Rejects:** restores discount factor; triggering anchor receives an
  integrity penalty of 1.0 weight via
  `BetaReputation.recordNegative(1.0)` on the INTEGRITY dimension
  (equivalent to one FAILED commitment). Mesh A sends a
  `SUSPENSION_LIFTED` notification to Mesh B's anchor peers via
  `FederationProvider` (signed by ≥2 T4 anchors). On receipt, Mesh B
  transitions `EMERGENCY_SUSPENDED → ACTIVE`, restoring its own
  discount factor.

Emergency suspension auto-expires after 48h on Mesh A if the
ratification vote has not concluded, preventing indefinite unilateral
action. Mesh B applies a 72h auto-expiry on its own
`EMERGENCY_SUSPENDED` state as a network-partition fallback: if
neither `FEDERATION_REVOKED` nor `SUSPENSION_LIFTED` is received
within 72h, Mesh B restores its discount factor autonomously and
returns to `ACTIVE`. The 72h exceeds Mesh A's 48h by a 24h margin to
absorb notification delivery delay.

Repeated false suspensions compound geometrically. After k false
suspension rejections, the triggering anchor's INTEGRITY dimension
accumulates `k × 1.0` negative evidence (subject to λ-decay between
events). At k=5, integrity score ≈ 1/(1+5) = 0.17, which falls below
T4 threshold for all default tier configurations, revoking the anchor's
ability to trigger further suspensions.

A peer with a temporarily stale tier classification (mid-recompute) that
receives an `EMERGENCY_SUSPEND` event uses its most recently computed
trust state. T4 status changes slowly (accumulated over many
interactions), so brief recompute lag is acceptable. Peers are expected
to recompute trust on receiving any significant METADATA event.

---

## 8. Federation Topology

Federation relationships are **bilateral pairs only**. If mesh A
federates with mesh B and mesh B federates with mesh C, mesh A receives
no trust signal from mesh C's DIDs. Each federation creates one synthetic
anchor; the anchor does not propagate transitively.

This falls naturally from the synthetic anchor model — the anchor's
outgoing edges point to mesh B's DIDs only, not to further synthetic
anchors. Making it explicit: transitive propagation is prohibited by
spec.

A consortium of N meshes that all mutually trust each other requires
N×(N-1)/2 bilateral federation votes. This is governance overhead for
large consortia but the correct security boundary — each pair
independently consents.

---

## 9. New Types and API Changes

### New types

| Type | Module | Description |
|------|--------|-------------|
| `FederationCredential` | `p2p-trust` | The hybrid credential (scores, vectors, metadata, chain head) |
| `FederationState` | `p2p-trust` | Handshake state machine — derived by replaying `FederationProjection` |
| `FederationProjection` | `p2p-trust` | Event log projection building `FederationState` from METADATA events |
| `FederationProvider` | `p2p-api` | SPI for inter-mesh federation communication (credentials, lifecycle messages) |
| `FederationMessage` | `p2p-api` | Type-discriminated message record (`type`, `payload`, `senderDid`, `signatures`) |
| `FederationMessageType` | `p2p-api` | Enum: `CREDENTIAL`, `OFFER`, `DECLINED`, `REVOKED`, `SUSPEND`, `SUSPENSION_LIFTED` |
| `FederationMessageHandler` | `p2p-api` | Callback for incoming federation messages (`void onMessageReceived(FederationMessage)`) |
| `AnchorEndpoint` | `p2p-trust` | Remote anchor routing address (`anchorDid`, `ed25519PublicKey`); libp2p PeerId derived from public key for DHT resolution |
| `FederationOffer` | `p2p-trust` | Signed offer document for handshake initiation |
| `FederatedDidsRegistry` | `p2p-trust` | Tracks which DIDs were introduced via federation |
| `FederationCredentialPushConfig` | `p2p-trust` | Material change threshold parameters (see below) |

### FederationState — projection-derived persistence

`FederationState` is **not separately persisted**. It is derived by
replaying `FederationProjection` over the event log, following the same
pattern as `GovernanceState`/`GovernanceProjection`. The projection
processes:

| Event | State mutation |
|-------|---------------|
| `GOVERNANCE_PROPOSE` (`MESH_FEDERATION` type) | Creates `FederationRecord` at `PENDING_OWN_VOTE` |
| `GOVERNANCE_VOTE` on federation proposal → `PASSED` | Transitions to `OFFER_SENT` |
| `GOVERNANCE_VOTE` on federation proposal → `FAILED`/`EXPIRED` | Transitions to `VOTE_FAILED` |
| `FEDERATION_CREDENTIAL` (incoming acceptance) | Transitions to `ACTIVE`; stores anchor keys and discountFactor |
| `FEDERATION_DECLINED` | Transitions to `DECLINED` |
| `GOVERNANCE_PROPOSE` (`revoke` action) → `PASSED` | Transitions to `REVOKING`; records grace period start |
| `EMERGENCY_SUSPEND` | Transitions to `EMERGENCY_SUSPENDED` |
| `GOVERNANCE_VOTE` on ratification → `PASSED` | Transitions `EMERGENCY_SUSPENDED → REVOKING` |
| `GOVERNANCE_VOTE` on ratification → `FAILED` | Transitions `EMERGENCY_SUSPENDED → ACTIVE` |
| `SUSPENSION_LIFTED` (received from remote) | Transitions `EMERGENCY_SUSPENDED → ACTIVE`; restores discount factor |
| `FEDERATION_REVOKED` (received from remote) | Transitions to `REVOKING` (if `ACTIVE` or `EMERGENCY_SUSPENDED`) |

Grace period expiry and credential expiry are computed at read time from
the timestamp recorded in the event, not as separate events (consistent
with how `GovernanceState.proposalStatus()` computes expiry from
`expiryTimestamp`).

The two auxiliary registries (`federatedDids`, `locallyActiveDids`) are
also projection-derived: `federatedDids` is populated by replaying
`FEDERATION_CREDENTIAL` events; `locallyActiveDids` is populated by
replaying all local COMMITMENT and METADATA events.

### TrustProjection.applyMetadataEvent() extension

The new federation METADATA event types are **not** processed by
`TrustProjection`. `TrustProjection` handles Beta reputation updates;
the federation event types drive state machine transitions in
`FederationProjection` and edge construction in the graph-building step.

`TrustProjection.applyMetadataEvent()` gains one new case:

```java
case "CROSS_MESH_VOUCH" -> applyCrossMeshVouch(state, entry);
```

`applyCrossMeshVouch()` records a positive integrity signal for the
vouching shared peer (the event author), analogous to a VOUCH: the peer
is staking its reputation on the attestation, and a correct attestation
is a reliability signal.

```java
private void applyCrossMeshVouch(TrustState state, EventLogEntry entry) {
    // Shared peer staked its reputation; record advisory positive
    state.forDid(entry.agentDid())
         .reputation(TrustDimension.INTEGRITY).recordPositive(0.25);
}
```

`FEDERATION_CREDENTIAL` and `EMERGENCY_SUSPEND` are processed entirely
by `FederationProjection`; `TrustProjection.applyMetadataEvent()` ignores
them (the existing silent fallthrough for unknown types is correct for
these).

`FederationProjection.apply()` stores data and transitions state within
`FederationState` — it does **not** mutate `InteractionGraph`. The
`EventLogProjection<S>` interface receives only `(S state,
EventLogEntry entry)` — no external references are accessible. This is
consistent with all existing projections (`GovernanceProjection`,
`TrustProjection`, `CommitmentProjection`, `MessageViewProjection`,
`EnhancedCommitmentProjection`).

`FederationProjection` handles:

- **`FEDERATION_CREDENTIAL`** — verifies signatures against stored
  anchor public keys in `FederationState`; if valid: stores the
  credential's score map, trust vectors, and metadata in
  `FederationState`. Records credential timestamp for expiry
  computation. Updates `federatedDids` set in state.
- **`EMERGENCY_SUSPEND`** — transitions `FederationState` to
  `EMERGENCY_SUSPENDED`; stores the suspension timestamp.
- **`SUSPENSION_LIFTED`** (received) — transitions `FederationState`
  from `EMERGENCY_SUSPENDED → ACTIVE`.
- **`FEDERATION_REVOKED`** (received) — transitions `FederationState`
  to `REVOKING` if currently `ACTIVE` or `EMERGENCY_SUSPENDED`.

### Federation graph construction

`InteractionGraph` edges for federation are built **outside**
`FederationProjection`, at trust computation time — before
`NetworkTrustProjection.computeGlobalTrust()` is called. A
`buildFederationEdges(InteractionGraph, FederationState, TrustState)`
method (on `QhorusPeer` or a dedicated `FederationGraphManager`)
reads `FederationState` and populates edges:

For each federation that is `ACTIVE` with a non-expired credential:

1. `clearEdgesFrom(syntheticAnchorDid)` — remove outgoing edges from
   the synthetic anchor (anchor → foreign DIDs) from prior cycle
2. For each T4 anchor peer (determined from `TrustState` tier
   classification):
   - `removeEdge(t4AnchorDid, syntheticAnchorDid)` — remove the
     T4 → anchor edge from prior cycle. Without this step,
     `addInteraction` (which uses `merge(…, Double::sum)`) would
     accumulate `discountFactor × W` on each cycle, causing the
     effective discount factor to grow without bound.
   - `W = totalOutgoingWeight(t4AnchorDid)` — computed AFTER removing
     the stale federation edge, so W reflects only local interaction
     weight
   - If `W > 0`: `addInteraction(t4AnchorDid, syntheticAnchorDid,
     discountFactor × W)`
   - If all T4 anchors have `W = 0`: use `W = 1.0` (logged warning)
3. For each foreign DID in the stored credential scores:
   - `addInteraction(syntheticAnchorDid, foreignDid, score)`

For federations in `EMERGENCY_SUSPENDED`, `REVOKING`, `REVOKED`, or
`ACTIVE` with expired credential: **no edges are built**. Trust flow
through the synthetic anchor is zero by omission — not by zeroing
edge weights. This avoids the `addInteraction(…, 0)` pitfall:
`InteractionGraph.addInteraction()` uses `merge(to, value,
Double::sum)`, so adding zero to an existing edge is a no-op.

This separation follows the existing architecture: `InteractionGraph`
is built externally and passed to `computeGlobalTrust()` — no
existing `EventLogProjection` implementation mutates the graph.

### InteractionGraph API additions

| Method | Signature | Description |
|--------|-----------|-------------|
| `totalOutgoingWeight` | `double totalOutgoingWeight(String did)` | Sum of all outgoing edge weights for `did` |
| `removeNode` | `void removeNode(String did)` | Removes node and all edges to/from it |
| `removeEdge` | `void removeEdge(String from, String to)` | Removes a single directed edge; nodes are retained |
| `clearEdgesFrom` | `void clearEdgesFrom(String did)` | Removes all outgoing edges from `did`; node is retained |

`removeNode` is used at revocation grace period end to purge the
synthetic anchor and foreign-only DIDs. `clearEdgesFrom` is used by
the federation graph construction step (above) to replace the synthetic
anchor's outgoing edge set on each trust computation cycle. `removeEdge`
is used by the same step to clear T4 → anchor edges before re-adding
them, preventing `addInteraction`'s accumulating `merge(…, Double::sum)`
from growing the effective discount factor across cycles.

Implementation of `removeNode`:
```java
public void removeNode(String did) {
    nodes.remove(did);
    edges.remove(did);
    for (Map<String, Double> outgoing : edges.values()) {
        outgoing.remove(did);
    }
}
```

Implementation of `removeEdge`:
```java
public void removeEdge(String from, String to) {
    var outgoing = edges.get(from);
    if (outgoing != null) {
        outgoing.remove(to);
    }
}
```

Implementation of `clearEdgesFrom`:
```java
public void clearEdgesFrom(String did) {
    edges.remove(did);
    // node is retained in nodes set
}
```

### API changes

| Class | Change |
|-------|--------|
| `InteractionGraph` | Add `totalOutgoingWeight`, `removeNode`, `removeEdge`, `clearEdgesFrom` methods |
| `GovernanceProposal` | Extend `MESH_FEDERATION` action schema: `{meshId, discountFactor, anchorDids, anchorPublicKeys}` for offers; `{action: "revoke", federationId}` for revocation; `{action: "ratify-suspension", federationId}` for emergency suspension ratification |
| `GovernanceConfig` | Add `FederationCredentialPushConfig` for `MESH_FEDERATION` proposals (see below); add `maxForeignDids: int` and `minAnchorWeightCount: int` fields |
| `QhorusPeer` | Add `federationProvider(FederationProvider)` to builder; add `federatedDids` and `locallyActiveDids` registries; add `emergencySuspend(String federationId)` method |
| `TrustProjection` | Add `CROSS_MESH_VOUCH` case to `applyMetadataEvent()` |

### GovernanceConfig extensions for MESH_FEDERATION

`GovernanceConfig` is extended with two new configuration structures for
`MESH_FEDERATION` decisions. These are added as additional fields
alongside `DecisionConfig`:

```java
record FederationCredentialPushConfig(
    double massChangeFraction,    // default 0.05
    int    topRankThreshold,      // default 50
    long   minPushIntervalMs,     // default 86_400_000 (24h)
    int    maxForeignDids,        // default 500
    int    minAnchorWeightCount   // default 1 (min T4 anchors with W > 0)
) {}
```

`GovernanceConfig` gains a `federationPushConfig()` accessor that returns
the configured `FederationCredentialPushConfig` (or defaults). The
discount factor sum ceiling (0.5) is a hard-coded protocol limit enforced
in the `MESH_FEDERATION` proposal validator; it is not configurable (to
prevent governance from voting away the protection).

### New event types

| Event type | Domain | Description |
|-----------|--------|-------------|
| `CROSS_MESH_VOUCH` | `METADATA` | Shared peer attests T4 standing of foreign anchor DIDs (processed by `TrustProjection` only — records integrity signal for vouching peer) |
| `FEDERATION_CREDENTIAL` | `METADATA` | Credential push event (processed by `FederationProjection`) |
| `FEDERATION_DECLINED` | `METADATA` | Remote mesh declines federation offer (processed by `FederationProjection`) |
| `EMERGENCY_SUSPEND` | `METADATA` | T4 anchor triggers emergency federation suspension (processed by `FederationProjection`) |
| `SUSPENSION_LIFTED` | `METADATA` | Remote mesh lifts emergency suspension after ratification rejection (processed by `FederationProjection`) |
| `FEDERATION_REVOKED` | `METADATA` | Remote mesh signals revocation of federation (processed by `FederationProjection`) |

---

## 10. Protocol Compliance

| Protocol | Compliance |
|----------|------------|
| `p2p-no-network-identity-leak` | Federation offers and credentials contain DIDs and public keys only — no transport addresses. Cross-mesh anchor routing uses libp2p DHT resolution from Ed25519 public keys at connection time. |
| `ledger-no-credentials-or-pii-in-content` | Federation credentials are not written to `MessageLedgerEntry.content`. Credential data is stored in `FederationState` (projection-derived; not written to the ledger). |
| `system-sender-trust-exemption` | Synthetic anchor DIDs (`did:mesh:<meshId>`) are `InteractionGraph` nodes used in trust computation — they are not qhorus message senders in the Quarkus `MessageService.dispatch()` layer. The system-sender-trust-exemption protocol applies to dispatch-layer senders only and is irrelevant to `InteractionGraph` nodes. No special handling of synthetic anchor DIDs is required at the dispatch layer. |

---

## References

- `InteractionGraph.java` — weighted edge graph for trust computation
- `NetworkTrustProjection.java` — EigenTrust iterative convergence
- `TrustProjection.java` — per-DID trust vector computation from event log
- `GovernanceProjection.java` — governance vote processing (pattern for `FederationProjection`)
- `GovernanceConfig.java` — per-decision-type configuration (MESH_FEDERATION: 75% quorum, T4 proposer, 7 days)
- `GovernanceProposal.java` — proposal with JsonNode action payload
- `TransportProvider.java` — intra-mesh transport SPI (FederationProvider parallels this)
- `QhorusPeer.java` — peer lifecycle and trust state management
- `docs/guides/pseudonymous-trust-model.md` §13 (trust federation), §6 (bootstrap layers), §4 (equivocation)
- `docs/protocols/casehub/p2p-no-network-identity-leak.md`
- `docs/protocols/casehub/ledger-no-credentials-or-pii-in-content.md`
- `docs/protocols/casehub/system-sender-trust-exemption.md`
- casehubio/qhorus#599 — equivocation detection and trust-weighted governance (dependency)

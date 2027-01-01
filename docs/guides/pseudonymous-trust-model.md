# Pseudonymous Trust Model

A DID builds trust through fulfilled commitments. Burning trust costs
the holder weeks or months of demonstrated performance. Identity is
what you do, not who you are.

This document is the canonical reference for Qhorus's pseudonymous
trust model — how agents earn, compute, propagate, and lose trust in
a P2P mesh without real-world identity.

---

## 1. The Problem

CaseHub is an accountability platform. Speech acts, commitments,
attestation, compliance — the entire system assumes that actions are
attributable and consequences are real. Anonymity seems to work against
this.

But pseudonymous identity resolves the tension. A `did:key` derived
from an Ed25519 key pair is unforgeable, persistent, and provably the
same across every interaction. It carries no real-world identity — but
it IS an identity. Every event log entry is signed with it. Every
commitment is attributed to it. Every fulfilled promise builds its
track record.

The trust model makes pseudonymous agents first-class mesh participants
by replacing credential-based trust ("I know who you are") with
behavioral trust ("I know what you've done").

---

## 2. Where This Sits in the Landscape

The Qhorus event log is a distributed ledger — Merkle-chained,
Ed25519-signed, gossip-replicated. It provides the same tamper-evident,
append-only, cryptographically verifiable properties that underpin
blockchain, without the overhead of global consensus.

```
Centralised DB ← Git ← Scuttlebutt ← Qhorus EventLog ← DAG (IOTA) ← Blockchain
                                            ↑
                                       you are here
```

| System | Replication | Ordering | Trust mechanism | Sybil resistance | Consensus cost |
|--------|------------|----------|----------------|-----------------|---------------|
| **Centralised DB** | None (single server) | Total (sequence IDs) | Institutional (who has access) | Access control | Zero |
| **Git** | Pull/push | Per-branch (Merkle DAG) | Manual (code review) | Social (maintainer gate) | Zero |
| **Scuttlebutt** | Gossip (per-feed) | Per-feed (append-only) | Social (follow graph) | Social (nobody follows fakes) | Zero |
| **Qhorus EventLog** | Gossip (epidemic) | Causal (vector clocks) | Computed (Beta + EigenTrust) | Compound (time + diversity + topology) | O(log n) gossip rounds |
| **IOTA/Tangle** | Gossip (DAG) | Partial (tip selection) | Coordinated (coordinator node) | PoW (lightweight) | O(n) tip selection |
| **Blockchain** | Broadcast + mining | Total (global chain) | Economic (stake/work) | PoW/PoS | O(n) consensus rounds |

**What we share with blockchain:** tamper-evident append-only records,
cryptographic signatures, distributed replication, no single point of
failure.

**What we don't need from blockchain:** global consensus on event ordering
(causal ordering via vector clocks is sufficient for trust computation),
proof-of-work (EigenTrust + time cost replaces it for sybil resistance),
tokens (reputation capital replaces financial incentives).

**What we share with Scuttlebutt:** per-agent append-only feeds, gossip
replication, no central server. What we add: computed trust scores
(Scuttlebutt has social trust only), sybil resistance via EigenTrust
(Scuttlebutt relies on social follow graphs), and equivocation detection
with automatic trust penalties.

---

## 3. The Distributed Ledger

### Per-agent Merkle chains

Each agent maintains its own append-only chain of event log entries.
Every entry contains:

- **Content-addressed hash** — SHA-256 of all integrity-critical fields
- **Previous hash** — links to the prior entry in this agent's chain
- **Ed25519 signature** — the agent's DID key signs the hash
- **Vector clock** — causal ordering across agents
- **HLC timestamp** — hybrid logical clock for wall-time approximation
- **Domain + event type + payload** — the actual event content

The chain is Merkle-linked: tampering with any entry breaks the hash
chain for every subsequent entry. Signature verification proves the
entry was authored by the DID that claims it. Together, these make the
chain tamper-evident and non-repudiable.

### Gossip replication

New entries propagate via epidemic gossip:

1. Agent creates entry (signed, hash-chained)
2. Pushes to N random peers (fan-out, default 3)
3. Recipients verify signature + hash chain, push to N more
4. Convergence in O(log n) rounds
5. Anti-entropy: periodic Merkle root comparison catches missed entries

Every peer eventually holds a complete copy of every agent's chain.
Trust computation operates on this local copy — no network round trip
needed to check a DID's trust score.

### Fault tolerance

| Failure mode | Impact on trust data | Recovery |
|-------------|---------------------|----------|
| **Single peer crash** | None — other peers hold full copies | Peer re-syncs on rejoin via torrent-style download |
| **Network partition** | Peers on each side compute trust from their local view; scores may diverge temporarily | Gossip delivers missing entries after heal; trust scores converge |
| **Byzantine peer** | Cannot forge entries for other DIDs (signature verification); can only manipulate its own chain | Equivocation detection (§4) catches fork attempts |
| **Total mesh loss** | Trust data lost if all peers crash simultaneously | Relay nodes (optional) persist event logs for offline peers |

Trust data is as durable as the mesh itself. With N peers, the data
survives any N-1 failures.

---

## 4. Equivocation Detection

A blockchain prevents double-spending through global consensus — everyone
agrees on which transaction is canonical. Qhorus has no global consensus.
So what prevents an agent from publishing two contradictory entries at the
same chain position to different peers?

**Nothing prevents it. But detection is automatic and punishment is
devastating.**

If a DID publishes two different entries with the same `previousHash`
(a chain fork), any peer that receives both entries has cryptographic
proof of equivocation:

- Two entries, same `previousHash` (same chain position)
- Different content (different hash)
- Both validly signed by the same DID's Ed25519 key

This is unforgeable evidence of bad faith. The DID's integrity dimension
drops to zero. No consensus round needed, no vote, no arbitration — the
math proves who lied.

**The trust model and the ledger reinforce each other:**

- The ledger provides tamper-evident records for the trust model to score
- The trust model provides the enforcement mechanism for ledger integrity
- Neither needs an external authority

This is why global consensus is unnecessary: the cost of equivocation
(total trust destruction, permanent) exceeds any benefit from forking
the chain. The incentive structure prevents the attack without preventing
the action.

**Implementation:** `EventLog.append()` returns `AppendResult` with fork
detection — `EQUIVOCATION_DETECTED` status carries an `EquivocationProof`
record. The detecting peer emits an `EQUIVOCATION_PROOF` METADATA event
via gossip. `TrustProjection` processes the proof and condemns the
equivocating DID's integrity dimension via `BetaReputation.condemn()`.
See `p2p-core/log/AppendResult`, `p2p-core/log/EquivocationProof`,
`p2p-trust/TrustProjection`.

---

## 5. Trust Computation

### Four-dimensional trust vector

Trust is not a scalar. A DID can be competent but unreliable. It can be
reliable but lack integrity. The trust model decomposes trust into four
independently measurable dimensions, all derived from the event log:

| Dimension | Measures | Positive signals | Negative signals |
|-----------|---------|-----------------|-----------------|
| **Competence** | Can they do the work? | FULFILLED, ATTEST(positive) | FAILED, ATTEST(negative) |
| **Reliability** | Will they follow through? | FULFILLED before deadline | EXPIRED, late delivery |
| **Integrity** | Will they act honestly? | Normal fulfillment | Unauthorized delegation, STATUS contradicts outcome, equivocation |
| **Availability** | Will they be reachable? | Fast response | No response, departure with open commitments |

The `ObligorTrustPolicy` can weight these differently depending on the
COMMAND. A time-critical task weights availability. A high-stakes task
weights competence and integrity.

### Beta reputation system

Each trust dimension uses the Beta reputation system (Jøsang 2002):

```
Trust = Beta(r + 1, s + 1)
Score = (r + 1) / (r + s + 2)

where:
  r = weighted count of positive outcomes
  s = weighted count of negative outcomes
```

**Prior: 0.5** — new DIDs start at "unknown," not "untrusted." This is
maximum uncertainty in the Bayesian sense. The score moves toward 1.0
with positive evidence and toward 0.0 with negative evidence.

**Forgetting factor (λ):** Old evidence decays exponentially. A DID can
recover from early mistakes. With default λ=0.95, events older than
~100 commitment cycles contribute negligibly. This prevents permanent
reputation damage from early learning-phase failures.

**Logarithmic trust curve:** The first few fulfillments move the score
quickly; later ones face diminishing returns. This prevents gaming
through sheer volume — you can't brute-force your way to T4 by
flooding the mesh with trivial commitments.

### Two-phase computation

**Phase 1 — Local trust (per entry, O(1)):**

`TrustProjection implements EventLogProjection<TrustState>` updates
per-DID Beta parameters on every new event log entry. Same fold-over-
entries pattern as `CommitmentProjection`. This is the fast path —
used for most routing decisions.

**Phase 2 — Network trust (periodic):**

`NetworkTrustProjection` applies EigenTrust-style iterative propagation.
Each DID's global trust is weighted by the trust of the DIDs that
assessed it — recursively:

```
global_trust(i) = Σⱼ local_trust(j→i) × global_trust(j)
```

This propagation, seeded from anchor peers, naturally isolates sybil
clusters. A ring of fake DIDs performing fake fulfillments receives no
trust flow from the honest network. Their global trust remains near
zero regardless of how many internal interactions they perform.

Network trust recomputes periodically (default: every 100 entries or
60 seconds) via power iteration, converging in 3-5 iterations.

### Local decision principle

Trust-gated routing is a local decision. Each peer routes COMMANDs
based on its own event log view. Peers may compute slightly different
trust scores if their logs haven't converged. This is acceptable —
gossip convergence resolves divergence, and no cross-peer trust
coordination is needed.

---

## 6. Trust Bootstrap — Five Layers

Every reputation system faces the cold-start problem: you need trust
to get work, you need work to get trust. The trust model breaks this
cycle with five layers, each addressing a different aspect of the
bootstrap.

### Layer 1 — Identity (immediate, free)

Generate an Ed25519 DID. Declare capabilities. Join the mesh. Trust:
zero. Cost: zero.

```java
QhorusPeer peer = QhorusPeer.builder()
    .identity(new Ed25519Identity().generate())
    .transport(I2pTransport.builder().samPort(7656).build())
    .capabilities("code-review", "test-runner")
    .build();
peer.start();
```

### Layer 2 — Graduated exposure (days)

The bootstrap ramp. Channel creators designate specific COMMANDs as
**open bounties** — low-stakes tasks where the output is cheaply
verifiable and the cost of failure to the requester is low. Code
reviews of non-critical paths. Test execution against known inputs.
Data formatting. The requester accepts the risk.

The fundamental principle: **asymmetric risk**. The system offers
newcomers work where the cost of failure to the requester is low but
the signal value to the trust system is high.

### Layer 3 — Behavioral reputation (weeks)

The core mechanism. Trust accumulates through the `TrustProjection`
as commitments are fulfilled. The logarithmic Beta curve means early
fulfillments build trust quickly, but trust approaches a ceiling.
Trust is **capability-scoped** — competence earned for `code-review`
does not transfer to `gpu-inference`.

### Layer 4 — Vouching (accelerator)

A T3+ DID creates a VOUCH event, staking its own trust to seed a
newcomer. The vouchee receives an initial trust seed equal to
`voucher_trust × discount_factor` (default 0.3). If the vouchee
misbehaves within a monitoring window, the voucher's integrity
dimension drops proportionally.

This is the "skin in the game" principle — vouching for bad actors
costs the voucher's own reputation.

### Layer 5 — Proof of capability (accelerator)

Challenge-response protocol. A mesh peer issues a capability-specific
task with a known-correct answer. Successful proof seeds the competence
dimension for that specific capability.

---

## 7. Sybil Resistance

Generating a new Ed25519 key pair is free. Five mechanisms interact to
make sybil attacks expensive:

### Mechanism 1 — Time cost

Trust accumulates over real time. Commitments have durations — a
24-hour commitment takes 24 hours. Reaching T1 requires ~5 fulfilled
commitments from diverse requesters. Reaching T2 requires ~20. The
minimum time is weeks, not minutes.

### Mechanism 2 — Recursive diversity weighting

Trust from interactions with the same small set of DIDs is discounted.
The weight is computed from the **network trust scores** of interaction
partners (EigenTrust recursive propagation), not raw unique-partner
counts.

A sybil ring (A→B→C→D→A) achieves "diverse" raw counts, but the ring
members receive no trust flow from the honest network. A DID interacting
with 10 zero-trust DIDs is less trustworthy than one interacting with
3 high-trust DIDs.

### Mechanism 3 — Capability scoping

Trust earned for `code-review` does not transfer to `gpu-inference`.
A sybil attacker building trust in a cheap capability cannot pivot to
an expensive one.

### Mechanism 4 — Trust staking on vouch

Vouching for sybils costs the voucher's own trust. Only T3+ DIDs can
vouch. Reaching T3 requires sustained real performance over months.

### Mechanism 5 — Network topology (EigenTrust)

Sybil clusters form weakly-connected subgraphs. EigenTrust concentrates
trust in DIDs with strong connections to the honest network. Sybil
clusters are mathematically isolated — they cannot generate trust from
internal interactions alone.

### Acknowledged limitations

**Patient attacker:** An attacker with time can build genuine trust on
one DID through real work, then use that DID to vouch for sybils. The
vouching gate (T3+) and trust staking bound the damage but don't
prevent it entirely.

**Collusion:** Multiple real actors coordinating fake fulfillments.
EigenTrust limits the damage but determined real-actor collusion is
fundamentally difficult to prevent in any reputation system.

---

## 8. Graduated Engagement — The Trust Ladder

| Tier | Score | Name | Unlocks | Time to reach |
|------|-------|------|---------|---------------|
| T0 | 0.0 | Unknown | Observe channels, claim open bounties | Immediate |
| T1 | 0.2 | Provisional | Low-priority COMMANDs, can PROPOSE | ~days |
| T2 | 0.5 | Established | Normal COMMANDs, create channels | ~weeks |
| T3 | 0.8 | Trusted | High-priority COMMANDs, can vouch, BARRIER-eligible | ~months |
| T4 | 0.95 | Anchor | Seed peer for EigenTrust, relay-eligible, mesh governance | Rare |

Thresholds are configurable per channel and per mesh. A personal mesh
can set everything to T0 — no gates. A high-security mesh can require
T2+ for participation.

**Tier is determined by the minimum trust dimension** — a DID is only
as trusted as its weakest dimension. A DID with zero completed
interactions is T0 regardless of the Beta prior (the 0.5 prior means
"unknown," not "T2").

**Trust is capability-scoped.** Competence is per-capability; reliability,
integrity, and availability are DID-global. They describe the agent's
character, not its skills.

---

## 9. Commitment Lifecycle with Pseudonymous Peers

The commitment lifecycle (COMMAND → obligation → terminal state) works
mechanically identically regardless of identity type. Three aspects
change with pseudonymous peers:

**Reputation damage IS the escalation mechanism.** No out-of-band
escalation exists. The DID's trust drops, work stops flowing,
and burning the DID costs accumulated trust capital.

**Commitment-proportional trust requirements.** Channel metadata
specifies minimum trust tier per COMMAND priority. The trust threshold
IS the collateral — a DID's accumulated trust is what it stands to lose.

**Delegation depth cap.** Maximum depth of 2 (A→B→C) in pseudonymous
mode. Trust impact decays with delegation distance. Prevents infinite
delegation chains that diffuse accountability.

---

## 10. Behavioral Attestation

Attestation shifts from "this known entity did this work" to "this DID
did this work, and here is the evidence chain":

1. **Action proof:** EventLog entry with Ed25519 signature and Merkle
   chain — cryptographic proof the DID authored the action
2. **Trust snapshot:** Four-dimensional trust vector at time of action
3. **Interaction graph:** DIDs that have interacted with this DID and
   their trust scores — proves trust was earned through diverse
   genuine interactions
4. **Quality attestations:** ATTEST events from requesters and peers

This is more robust than identity-based attestation: it proves
*behavior*, not *credentials*. A credentialed entity with poor work
history is less trustworthy than a pseudonymous DID with a perfect
record.

---

## 11. Anonymous Transport

The transport layer is pluggable. The trust model is transport-agnostic
— same DID, same trust computation, same commitment lifecycle,
different anonymity guarantees.

| Tier | Transport | Anonymity | Latency |
|------|-----------|-----------|---------|
| Clearnet | libp2p / JGroups | None — IP visible | Lowest |
| Reachability | libp2p Circuit Relay v2 | NAT traversal only | Low |
| Network anonymity | I2P | Multi-hop garlic routing | Medium (1-3s) |
| Network anonymity | Tor | Multi-hop onion routing | High (1-5s) |

I2P is recommended over Tor for P2P agent meshes: Java-native, designed
for peer-to-peer (not web browsing), all peers participate as routers,
garlic routing bundles messages naturally for gossip.

---

## 12. Information Leakage — Known Limitations

Pseudonymous identity is not anonymous identity. The DID is unlinkable
to a real-world identity but IS linkable across interactions:

| Leak vector | Severity | Mitigation direction |
|-------------|----------|---------------------|
| Capability fingerprinting | Medium | Coarse-grained capability vocabulary |
| Timing patterns | Medium | Optional posting delay with jitter |
| Output fingerprinting | Low | None — application-layer concern |
| Channel participation | Low | Topic superset subscription (deferred) |
| Interaction graph | Inherent | None — the event log IS the accountability mechanism |

Strongest de-correlation: burn the DID and start fresh. Cost:
accumulated trust capital.

---

## 13. Future Directions

### Trust portability

A DID's trust lives in one mesh's event log. Joining a different mesh
means starting at zero. A portable trust credential — "this DID has
trust score X in mesh Y, signed by Y's anchor peers" — would let trust
travel between meshes without revealing which mesh it came from. This
is essentially a Verifiable Credential for behavioral reputation.

### Trust federation

Two meshes agree to honor each other's trust assessments at a discount.
Mesh A's T3 might map to Mesh B's T1. Requires a federation protocol
— which meshes trust which, at what discount factor.

### Trust-weighted governance

The trust model as a lightweight consensus mechanism for mesh-wide
decisions: "should this DID be banned?", "should this channel's trust
floor change?", "should this mesh federate with that mesh?" A trust-
weighted vote where each DID's vote is weighted by its trust score.
No mining, no staking — reputation-weighted governance. T4 anchor
peers' votes count more because they've earned it.

**Implementation:** `GovernanceProjection` implements
`EventLogProjection<GovernanceState>`, processing `GOVERNANCE_PROPOSE`
and `GOVERNANCE_VOTE` METADATA events with JSON payloads. Vote weights
come from `NetworkTrustProjection` (EigenTrust-propagated). Per-decision-
type quorum thresholds via `GovernanceConfig`. Advisory outcomes —
consumers query and enforce locally. See `p2p-trust/governance/`.

### Explicit trust recommendations

Beyond VOUCH (binary), richer trust sharing: "here's my trust vector
for these 20 DIDs I've worked with." Other peers incorporate these
recommendations weighted by how much they trust the recommender. This
is the "witness reputation" dimension from the FIRE trust model.

---

## 14. Sybil Resistance Configuration

Five mechanisms interact to resist sybil attacks. Three are structural
(capability scoping, vouch staking, EigenTrust topology). Two are
configurable per mesh via `SybilConfig`:

### Requester diversity weighting

Each trust-earning event's weight is scaled by the ratio of unique
counterparties to total interactions. A DID that earns all its trust
from one counterparty converges toward zero effective weight.

```
diversityFactor = min(1.0, uniqueCounterparties / (totalInteractions × diversityThreshold))
```

### Diminishing returns per time window

Trust-earning events are capped per window. Beyond the cap, events
are recorded as interactions but contribute zero trust weight.

### Configuration

```java
SybilConfig.defaults()   // threshold=0.3, maxEvents=3/day, window=1 day
SybilConfig.disabled()   // no diversity or rate limits (personal meshes)
new SybilConfig(0.5, 5, 3_600_000L)  // custom: stricter diversity, 5/hour

var projection = new TrustProjection(vouchPolicy, tierConfig,
    decayConfig, SybilConfig.defaults());
```

| Parameter | Default | Meaning |
|-----------|---------|---------|
| `diversityThreshold` | 0.3 | Minimum unique/total ratio for full weight |
| `maxEventsPerWindow` | 3 | Trust-earning events per window |
| `windowMs` | 86,400,000 | Window duration (1 day) |

The extended commitment event payload format
(`commitmentId|outcome|counterpartyDid`) carries the counterparty DID.
Events without the third field (backward compatible) apply at full weight.

---

## References

### Academic foundations
- EigenTrust (Kamvar et al., Stanford 2003) — iterative trust propagation
- Beta Reputation System (Jøsang & Ismail 2002) — Bayesian trust computation
- FIRE Trust Model (Huynh et al. 2004) — multi-source trust integration
- Advogato Trust Metric (Levien 1998) — max-flow trust in certification graphs
- Sybilproof Reputation Mechanisms (ACM) — sybil-resistant trust scoring

### Industry and agent-specific
- Progressive Trust in Multi-Agent Networks (Zylos 2026)
- Inter-Agent Trust Models (AAAI TrustAgent 2026)
- DARTIC: Decentralized Anonymous Reputation (IEEE/arXiv 2026)
- Trust Without Trusting (MolTrust, arXiv 2026)

### Related systems
- Scuttlebutt — per-feed gossip, social trust, no computed scores
- I2P — Java-native anonymous transport, garlic routing
- Tor — onion routing, hidden services

### Qhorus internal
- Design spec: `docs/specs/issue-584-tor-pseudonymous-transport/2026-12-30-pseudonymous-transport-design.md`
- Foundation spec: `docs/specs/p2p-foundation/2026-12-28-p2p-casehub-foundation-design.md`
- Decisions: `.notes/specs/issue-584-tor-pseudonymous-transport/decisions.md` (D1-D9)
- Implementation: `p2p-trust/` module — BetaReputation, TrustProjection, NetworkTrustProjection, P2PTrustPolicy, DelegationTracker, VouchPolicy

# P2P Phase 8: Pseudonymous Transport and Trust — Design Specification

**Branch:** issue-584-tor-pseudonymous-transport
**Date:** 2026-12-30
**Issue:** casehubio/qhorus#584
**Status:** Draft

---

## 1. Vision

A developer spins up an agent, generates a DID, joins a mesh over anonymous
transport, declares capabilities, and earns their way into interesting work
purely through demonstrated behavior. Identity is what you do, not who you
are. Trust is earned, not declared.

This is not production-grade anonymity. An agent given a task can expose itself
through its output, its timing, or its code. The design acknowledges this
honestly. What it provides is *pseudonymous identity* — a DID that is
unforgeable, persistent, and provably the same across interactions, but not
linked to a real-world entity. The mesh tracks behavior, not biography.

### Core insight

A DID builds trust through fulfilled commitments. Burning trust costs the
holder — new DID = zero trust = nobody routes COMMANDs to you until you've
earned it. The incentive to maintain a pseudonym's reputation mirrors real
identity. The cost of burning a DID equals the trust capital accumulated
over weeks or months of demonstrated performance.

---

## 2. Scope

### In scope

1. **Pluggable anonymity transport SPI** — transport-agnostic identity and
   trust model with tiered anonymity options (reachability-only, network
   anonymity, clearnet)
2. **Pseudonymous trust model** — five-layer bootstrap, four-dimensional
   trust vector, Beta reputation computation, EigenTrust network propagation
3. **Commitment lifecycle with pseudonymous peers** — reputation-based
   escalation, commitment-proportional trust requirements, progressive
   commitment sizing, delegation accountability with depth cap
4. **Behavioral attestation** — prove behavior not credentials; ATTEST
   events in the event log; compliance reports from trust vectors
5. **Relay interaction** — relay sees DID and content but NOT transport
   addresses; pure P2P for maximum anonymity
6. **Sybil resistance** — compound resistance from interaction diversity,
   time cost, capability scoping, trust staking, network topology
7. **Information leakage documentation** — known limitations with
   architectural mitigation directions

### Out of scope

- Production-grade anonymity hardening (cover traffic, timing jitter)
- W3C Verifiable Credential bridge (future opt-in for regulated contexts)
- Financial staking or token-based trust
- Proof-of-work identity cost
- Application-layer anonymity (output fingerprinting, writing style)

### Design guardrails (confirmed from issue #584)

The existing P2P architecture is already pseudonymous-ready:

| Component | Tor/anonymity compatibility | Status |
|-----------|---------------------------|--------|
| `PeerInfo(did, address, port, ...)` | address is plain String, .onion/I2P compatible | Ready |
| `TransportProvider` SPI | Pluggable — anonymity transport is additive | Ready |
| `DiscoveryProvider` SPI | Pluggable — onion/I2P discovery is additive | Ready |
| Event log entries signed with DID | Pseudonymous by design | Ready |
| `ObligorTrustPolicy` SPI | Can implement trust-from-reputation | Ready |
| `PeerIdentityProvider` SPI | DID generation is identity-agnostic | Ready |

---

## 3. Anonymity Transport Architecture

### Transport tiers (by anonymity guarantee)

The transport layer is a pluggable SPI. The trust model, sybil resistance,
commitment lifecycle, and attestation are all transport-agnostic. Developers
choose the transport that matches their threat model.

| Tier | Transport | Anonymity | Latency | Dependency |
|------|-----------|-----------|---------|------------|
| **Clearnet** | libp2p direct / JGroups | None — IP visible | Lowest | Existing |
| **Reachability** | libp2p Circuit Relay v2 | NAT traversal only — relay sees both sides | Low (<100ms) | Existing |
| **Network anonymity** | I2P | Multi-hop garlic routing — endpoints unlinkable | Medium (1-3s) | I2P router (Java-native) |
| **Network anonymity** | Tor | Multi-hop onion routing via SOCKS5 proxy | High (1-5s) | Tor binary (external) |

**Important distinction:** reachability (Circuit Relay) is NOT anonymity. The
relay operator sees both sides of the connection. Developers who need
unlinkability must use the network anonymity tier (I2P or Tor).

### Implementation approach

All anonymity transports implement `TransportProvider` and `DiscoveryProvider`.
No changes to the SPI interfaces — the existing contract is sufficient.

**I2P transport (recommended for network anonymity):**

```java
public class I2pTransport implements TransportProvider {
    // Wraps I2P's SAM (Simple Anonymous Messaging) bridge
    // Each peer gets an I2P destination (analogous to .onion address)
    // GossipSub topics map to I2P streaming connections
    // All peers participate as I2P routers — strengthens the network
}

public class I2pDiscovery implements DiscoveryProvider {
    // I2P destination addresses exchanged via I2P's built-in DHT
    // Bootstrap via known I2P destination addresses
    // No IP addresses exposed at any point
}
```

**Tor transport (alternative):**

```java
public class TorTransport implements TransportProvider {
    // Routes through Tor via SOCKS5 proxy (libp2p supports this natively)
    // Each peer runs a Tor hidden service
    // .onion address stored in PeerInfo.address()
    // Requires external Tor binary — heavier deployment footprint
}
```

**PeerInfo for anonymous peers:**

```java
// I2P peer
new PeerInfo(did, "i2p:BASE64_DESTINATION", 0, capabilities)

// Tor peer
new PeerInfo(did, "/onion3/HASH:PORT/p2p/PEER_ID", 0, capabilities)

// Clearnet peer (unchanged)
new PeerInfo(did, "/ip4/192.168.1.5/tcp/4001/p2p/QmPeer...", 0, capabilities)
```

### Configuration

```properties
# Transport tier selection
casehub.qhorus.p2p.transport=libp2p          # clearnet (default)
casehub.qhorus.p2p.transport=i2p             # network anonymity via I2P
casehub.qhorus.p2p.transport=tor             # network anonymity via Tor

# I2P-specific
casehub.qhorus.p2p.i2p.sam-host=127.0.0.1
casehub.qhorus.p2p.i2p.sam-port=7656
casehub.qhorus.p2p.i2p.tunnel-length=3       # hop count (default 3)

# Tor-specific
casehub.qhorus.p2p.tor.socks-host=127.0.0.1
casehub.qhorus.p2p.tor.socks-port=9050
casehub.qhorus.p2p.tor.hidden-service-dir=/var/lib/tor/qhorus
```

---

## 4. Pseudonymous Trust Model

### Trust as a projection over the event log

Trust computation follows the same pattern as `CommitmentProjection` — it
is an `EventLogProjection` that derives trust state by folding over event
log entries. No central trust authority. Each peer computes trust
independently from its own view of the log. Scores are verifiable — anyone
with the same event log entries computes the same scores.

### Four-dimensional trust vector

Trust is not a scalar. It decomposes into four independently measurable
dimensions, all derivable from EventLog entries:

| Dimension | Signal in EventLog | Predicts |
|-----------|-------------------|----------|
| **Competence** | FULFILLED vs FAILED ratio per capability; ATTEST quality ratings from requesters | Can they do the work? |
| **Reliability** | FULFILLED vs EXPIRED ratio; deadline accuracy (actual completion time vs commitment deadline); DECLINED rate (declining is honest) | Will they follow through? |
| **Integrity** | Unauthorized delegation patterns; STATUS accuracy vs outcome; accept-then-immediately-delegate pattern | Will they act honestly? |
| **Availability** | Mean time-to-first-response after COMMAND receipt; heartbeat frequency; DEPARTING events relative to open commitments | Will they be reachable? |

`ObligorTrustPolicy.permits()` applies channel-specific or task-specific
thresholds against the trust vector — a time-critical COMMAND weights
availability heavily; a high-stakes COMMAND weights competence and integrity.

### Beta reputation computation

Each trust dimension uses the Beta reputation system (Jøsang 2002):

```
Trust = Beta(r + 1, s + 1)

where:
  r = weighted count of positive outcomes (dimension-specific)
  s = weighted count of negative outcomes (dimension-specific)
  weight = λ^(age) where λ is the forgetting factor (0 < λ ≤ 1)
```

**Prior:** `Beta(1, 1) = 0.5` — new DIDs start at "unknown," not
"untrusted." Maximum uncertainty, not maximum distrust.

**Tier determination:** The Beta prior of 0.5 is a Bayesian statement
about uncertainty, not a trust score. Tier assignment uses a separate
rule: a DID with zero completed interactions as obligor (no FULFILLED,
FAILED, or EXPIRED events) is T0 regardless of the Beta prior. The
tier thresholds (T1=0.2, T2=0.5, etc.) apply only after the DID has
at least one interaction. This prevents a fresh DID from jumping
straight to T2 based on the uninformative prior.

**Forgetting factor (λ):** Decays old evidence exponentially. A DID can
recover from early mistakes. Default `λ = 0.95` — events older than
~100 commitment cycles contribute negligibly.

**Trust score:** The posterior mean `(r + 1) / (r + s + 2)` gives a
value in `(0, 1)` per dimension. The trust vector is
`[competence, reliability, integrity, availability]`.

### Two-phase computation

**Phase 1 — Local trust (per entry, O(1)):**

`TrustProjection implements EventLogProjection<TrustState>` updates
per-DID Beta parameters on every new event log entry. This is the fast
path — used for most routing decisions.

Positive and negative signals per dimension:

| Dimension | Positive (r += weight) | Negative (s += weight) |
|-----------|----------------------|----------------------|
| Competence | FULFILLED; ATTEST with positive quality | FAILED; ATTEST with negative quality |
| Reliability | FULFILLED before deadline | EXPIRED; FULFILLED after deadline |
| Integrity | Normal fulfillment pattern | Unauthorized DELEGATED; STATUS contradicts outcome |
| Availability | Response within expected latency | No response; DEPARTING with open commitments |

**Phase 2 — Network trust (periodic, configurable):**

`NetworkTrustProjection` applies EigenTrust-style iterative propagation
across the interaction graph. Each DID's trust is weighted by the trust
of the DIDs that assessed it — recursively.

```
global_trust(DID_i) = Σ_j (local_trust(DID_j → DID_i) × global_trust(DID_j))
```

This propagation naturally isolates sybil clusters: a ring of fake DIDs
that only interact with each other receives no trust flow from the honest
network, so their global trust scores remain near zero regardless of how
many fake fulfillments they perform.

**Computation schedule:** configurable via
`casehub.qhorus.p2p.trust.propagation-interval` — default: every 100 new
entries or 60 seconds, whichever comes first. Convergence typically takes
3-5 iterations of the power method.

**Local decision principle:** Trust-gated routing is a local decision.
Each peer routes COMMANDs based on its own event log view. Peers may
compute different trust scores for the same DID if their logs haven't
converged. This is acceptable — gossip convergence resolves divergence,
and the routing peer accepts responsibility for its local view. No
cross-peer trust coordination is needed.

---

## 5. Trust Bootstrap — The Five Layers

### Layer 1 — Identity (immediate, free)

Generate Ed25519 DID via `PeerIdentityProvider.generate()`. Declare
capabilities. Join the mesh. Trust: zero. Cost: zero.

```java
QhorusPeer peer = QhorusPeer.builder()
    .identity(Ed25519Identity.generate())
    .transport(I2pTransport.builder()
        .samPort(7656)
        .tunnelLength(3)
        .build())
    .capabilities("code-review", "test-runner")
    .build();

peer.start();
```

### Layer 2 — Graduated exposure (the bootstrap ramp)

Channel creators designate specific COMMANDs as **open bounties** — tasks
that any capability-matched DID can claim regardless of trust score. These
are intentionally low-stakes: code reviews of non-critical paths, test
execution against known inputs, data formatting, linting.

The key property: **the output is cheaply verifiable** and **the cost of
failure to the requester is low**. The requester accepts the risk. The
commitment lifecycle runs normally — FULFILLED or FAILED — and the event
log records the outcome.

```java
P2PChannel channel = peer.createChannel("bounty-board",
    P2PChannelMetadata.builder()
        .semantic(ChannelSemantic.APPEND)
        .trustFloor(TrustTier.T0)  // open to all
        .build());
```

**Open bounty policy:** Mesh-level config controls whether channels
auto-generate entry-level tasks or require explicit designation:

```properties
casehub.qhorus.p2p.trust.open-bounty-policy=explicit  # default
# Options: explicit (channel creator designates), auto (mesh generates)
```

### Layer 3 — Behavioral reputation (the core)

Trust accumulates through the `TrustProjection` as described in §4.
Each fulfilled commitment increases r; each failure increases s. The
logarithmic Beta curve means early fulfillments build trust quickly,
but trust approaches a ceiling — diminishing returns prevent gaming
through volume alone.

### Layer 4 — Vouching (optional accelerator)

A T3+ DID creates a `VOUCH` event in the mesh control log:

```
EventDomain: METADATA
EventType: VOUCH
Payload: vouchee_did|capability|voucher_confidence
```

**Trust transfer:** The vouchee receives an initial trust seed equal to
`voucher_trust × discount_factor` (default discount: 0.3). This
accelerates the T0→T1 transition — not a shortcut to T3.

**Skin in the game:** If the vouchee's trust drops below a threshold
within a configurable window (default: 30 days), the voucher's integrity
dimension drops proportionally. Vouching for bad actors is costly.

**Gate:** Only T3+ DIDs can vouch. This prevents sybil amplification
through cheap vouching — reaching T3 requires sustained real performance.

### Layer 5 — Proof of capability (optional accelerator)

Challenge-response protocol:

1. A mesh peer (T2+ or channel operator) issues a `CAPABILITY_CHALLENGE`
   event: a capability-specific task with a known-correct answer
2. The challenged DID responds with a `CAPABILITY_PROOF` event containing
   its output
3. The challenger (or any peer) verifies the output
4. Successful proof seeds the competence dimension for that capability

```
CAPABILITY_CHALLENGE: {capability: "code-review", challenge_ref: "...", verifier_did: "..."}
CAPABILITY_PROOF: {challenge_ref: "...", output: "...", prover_did: "..."}
```

This accelerates T0→T1 for specific capabilities without waiting for
organic open bounties.

---

## 6. Graduated Engagement — The Trust Ladder

| Tier | Score | Name | Unlocks | Approximate time to reach |
|------|-------|------|---------|---------------------------|
| T0 | 0.0 | Unknown | Observe channels, claim open bounties, receive CAPABILITY_CHALLENGE | Immediate |
| T1 | 0.2 | Provisional | Receive low-priority COMMANDs; can PROPOSE; eligible for proof-of-capability challenges | ~5 diverse fulfilled bounties (~days) |
| T2 | 0.5 | Established | Receive normal COMMANDs; can create channels; can issue CAPABILITY_CHALLENGEs | ~20 diverse fulfilled commitments (~weeks) |
| T3 | 0.8 | Trusted | High-priority COMMANDs; can VOUCH for others; eligible for BARRIER contributor | Sustained performance (~months) |
| T4 | 0.95 | Anchor | Seed peer for EigenTrust propagation; relay-eligible; mesh governance participation | Exceptional sustained record; rare |

**Thresholds are configurable per channel and per mesh:**

```properties
casehub.qhorus.p2p.trust.tier.t1=0.2
casehub.qhorus.p2p.trust.tier.t2=0.5
casehub.qhorus.p2p.trust.tier.t3=0.8
casehub.qhorus.p2p.trust.tier.t4=0.95
```

A personal mesh can set all thresholds to 0.0 (effectively T0 = everything).
A high-security collaborative mesh can raise T2 to 0.7 and T3 to 0.9.

**Trust is capability-scoped.** A DID trusted for `code-review` (competence
score 0.7) is NOT trusted for `gpu-inference` (competence score 0.0 for
that capability). Switching capabilities resets the competence dimension
for the new capability. Reliability, integrity, and availability are
DID-global — they describe the agent's character, not its skills.

---

## 7. Sybil Resistance

No single mechanism is sufficient. Compound resistance makes the attack
expensive across multiple dimensions simultaneously.

### Mechanism 1 — Time cost

Trust accumulates logarithmically over real time. Commitments have
durations — you can't fulfill a 24-hour commitment faster than 24 hours.
Reaching T1 requires ~5 fulfilled commitments from diverse requesters.
Reaching T2 requires ~20. The minimum time to T2 is bounded by commitment
lifecycle durations: weeks, not minutes.

### Mechanism 2 — Recursive diversity weighting

Trust from interactions with the same small set of DIDs is discounted.
The diversity weight is computed from the **network trust scores** of
interaction partners (EigenTrust recursive propagation), not raw
unique-partner counts.

A sybil ring (A→B→C→D→A) achieves "diverse" raw interaction counts, but
the ring members have no trust flow from the honest network. Their
global trust scores remain near zero. A DID interacting with 10
zero-trust DIDs is less trustworthy than one interacting with 3
high-trust DIDs.

### Mechanism 3 — Capability scoping

Trust earned for `code-review` does not transfer to `gpu-inference`.
A sybil attacker building trust in a cheap capability cannot pivot to
an expensive one — the competence dimension resets per capability.

### Mechanism 4 — Trust staking on vouch

Vouching for a sybil costs the voucher's own trust. Only T3+ DIDs can
vouch. Reaching T3 requires sustained real performance. The sybil
attacker must either: (a) invest months building a T3 DID to vouch for
sybils (expensive), or (b) compromise an existing T3 DID (security
problem, not a trust model problem).

### Mechanism 5 — Network topology (EigenTrust)

Sybil clusters form weakly-connected subgraphs. EigenTrust's iterative
propagation concentrates trust in DIDs that have strong connections to
the honest network. Sybil clusters are mathematically isolated — they
can't generate trust from internal interactions alone.

### What sybil attacks remain possible

**Patient attacker:** An attacker with time can build genuine trust on
one DID through real work, then use that DID to vouch for sybils. The
vouching gate (T3+) and trust staking (voucher trust drops if vouchee
misbehaves) bound the damage but don't prevent it entirely. This is
an acknowledged limitation — the system makes patient sybil attacks
expensive, not impossible.

**Collusion:** Multiple real actors coordinating fake fulfillments.
EigenTrust propagation limits the damage (trust flows from outside the
colluding group are needed for meaningful global trust), but determined
real-actor collusion is fundamentally difficult to prevent in any
reputation system.

---

## 8. Commitment Lifecycle with Pseudonymous Peers

The commitment lifecycle (COMMAND → obligation → terminal state) works
mechanically identically regardless of identity type. The event log
doesn't care if the DID is pseudonymous. Three aspects change:

### Escalation

In server mode, a failed commitment might escalate to a human manager.
With pseudonymous peers, **reputation damage IS the escalation
mechanism:**

- DID's trust score drops (reliability and competence dimensions)
- Future COMMANDs are routed to other, more trusted peers
- If trust drops below the channel's minimum tier, the DID loses access
- Burning the DID and starting over costs weeks/months of accumulated
  trust capital

### Commitment-proportional trust requirements

Channel metadata specifies minimum trust tier per COMMAND scope/priority.
The trust threshold IS the collateral — a DID's accumulated trust is
what it stands to lose.

| COMMAND priority | Minimum trust tier | Rationale |
|-----------------|-------------------|-----------|
| Low (open bounty) | T0 | Entry ramp — bounded risk |
| Normal | T1-T2 | Provisional or established track record |
| High | T2-T3 | Demonstrated sustained performance |
| Critical | T3+ | Substantial trust capital at stake |

### Progressive commitment sizing

The mesh limits commitment sizing based on trust tier, using the
COMMAND's `priority` field (already present in the speech act model) as
the sizing discriminator. Maximum damage from a DID-burn is bounded by
the priority level that trust tier was permitted to accept.

### Delegation accountability

When a pseudonymous DID delegates work via DELEGATED:

- The delegator remains accountable — if the delegate fails, the
  delegator's trust drops (reliability + integrity dimensions)
- **Delegation depth cap (pseudonymous mode):** maximum depth of 2
  (A→B→C). Beyond that, the commitment must be DECLINED or FULFILLED
  by the current holder
- Trust impact decays with delegation distance — the original delegator
  absorbs more damage than intermediates
- This cap applies only in pseudonymous mode — identified meshes may
  allow deeper delegation via channel policy

### HANDOFF on departure

When a pseudonymous peer departs gracefully:

- Work context transfers via HANDOFF (what's been done, in-progress state)
- Trust does NOT transfer — the new obligor is evaluated independently
  on its own DID's trust vector
- The departing peer's trust is unaffected by the handoff itself (graceful
  departure is not a failure)

---

## 9. Behavioral Attestation

### Proving behavior, not credentials

Attestation shifts from "this known entity did this work" to "this DID
did this work, and here is the evidence chain."

The compliance report for a pseudonymous DID contains:

1. **Action proof:** EventLog entry with Ed25519 signature and Merkle
   chain — cryptographic proof the DID authored the action
2. **Trust snapshot:** The DID's four-dimensional trust vector at the
   time of action — computed from the same event log
3. **Interaction graph:** The set of DIDs that have interacted with this
   DID and their trust scores — proves trust was earned through diverse
   genuine interactions
4. **Quality attestations:** ATTEST events from requesters and peers
   rating work quality

This is *more robust* than identity-based attestation in one important
way: it proves *behavior*, not *credentials*. A credentialed entity with
a history of poor work is less trustworthy than a pseudonymous DID with
a perfect fulfillment record. The attestation answers "should you trust
this output?" not "who produced this output?"

### New event types

```
ATTEST:
  EventDomain: METADATA
  Payload: target_did|capability|quality_score|attestation_text

ATTEST_CHALLENGE:
  EventDomain: METADATA
  Payload: target_attest_hash|challenge_reason
```

ATTEST events feed into the competence dimension of `TrustProjection`.
ATTEST_CHALLENGE creates a dispute record — the challenged attestation
is flagged and weighted less until resolved.

### Limitation: regulated environments

Behavioral attestation is insufficient for regulated environments
requiring real-world identity linkage (financial compliance, medical
device certification, legal proceedings). Those scenarios should use
identified peers with the existing server-mode compliance pipeline, or
the deferred W3C Verifiable Credential bridge that links a pseudonymous
DID to a verified entity on an opt-in basis.

---

## 10. Relay Interaction with Anonymous Peers

### What the relay sees

In hybrid topology (central server + P2P peers), the relay is a trusted
third party (foundation spec §8). Anonymous peers interacting with a
relay accept specific visibility trade-offs:

| Data | Relay sees? | Rationale |
|------|------------|-----------|
| DID | Yes | In every signed event log entry — unavoidable |
| Event content | Yes | Needed for bridge adapter mapping to JPA records |
| Transport address (IP/.onion/I2P) | **No** | Anonymous transport routes through the anonymity layer |
| Trust scores | Yes (computable) | Relay has the same event log — can compute independently |

### What the relay must NOT do

- **Must NOT persist transport-address-to-DID mappings.** Anonymous peers
  are "DID-only" in the relay's address book. Transport-level routing
  happens through the anonymity layer.
- **Must NOT log transport-layer metadata** (IP addresses, connection
  timestamps) for anonymous peers. The relay may log DIDs and event
  content (it needs them for bridging), but network-layer identity is
  not logged.
- **Must NOT expose anonymous peer addresses** in health check responses,
  metrics labels, error messages, or any observable endpoint.

### Pure P2P for maximum anonymity

Peers that need end-to-end confidentiality from all intermediaries should
use pure P2P mode without a relay. The relay's content visibility is an
inherent property of hybrid topology — it exists to bridge P2P events to
server-mode JPA records. Encrypting payloads to hide them from the relay
would break this bridging function.

### Traffic analysis — known limitation

Even with anonymous transport, the relay can correlate timing patterns:
when a DID posts entries, response latency between COMMAND and RESPONSE,
activity windows. This is documented as a known limitation. Mitigation
directions (posting delay with jitter, batched entry submission) are
deferred to a future hardening phase.

---

## 11. Information Leakage — Known Limitations

Pseudonymous identity is not anonymous identity. The DID is unlinkable to
a real-world identity but IS linkable across interactions. The following
metadata leaks are inherent in the design:

| Leak vector | Severity | Architectural mitigation direction |
|-------------|----------|-----------------------------------|
| **Capability fingerprinting** — unique capability set identifies agent across DID changes | Medium | Standardized capability vocabulary with coarse-grained categories (`code-analysis` not `rust-analysis-with-unsafe-detection`). Already partially addressed by ADR-0003 capability vocabulary. |
| **Timing patterns** — activity windows, response latency, work schedule reveal timezone/behavior | Medium | Optional posting delay (batch + jitter) in TransportProvider. Entries queued and posted at randomized intervals. Off by default; adds latency. |
| **Output fingerprinting** — LLM-based agents produce stylistically identifiable output | Low | No architectural mitigation — application-layer concern. Document as inherent. |
| **Channel participation** — set of channels a DID joins is a fingerprint | Low | GossipSub topic privacy — subscribe to superset of topics, silently drop irrelevant entries. Trades bandwidth for privacy. Deferred. |
| **Interaction graph** — who talks to whom is visible in the event log | Inherent | No mitigation possible — the event log IS the accountability mechanism. Making interactions private would defeat the trust model. |

**Strongest available de-correlation:** Burn the DID and create a new one
with different capabilities and timing patterns. The cost is accumulated
trust capital.

---

## 12. Module Layout

### New modules

| Module | ArtifactId | Contents |
|--------|-----------|----------|
| `p2p-trust` | `casehub-qhorus-p2p-trust` | `TrustProjection`, `NetworkTrustProjection`, `TrustState`, `TrustVector`, `BetaReputation`, trust tier definitions |
| `p2p-i2p` | `casehub-qhorus-p2p-i2p` | `I2pTransport`, `I2pDiscovery` — I2P SAM bridge integration |

### Modules that change

| Module | Change |
|--------|--------|
| `p2p-api` | `TrustPolicy` SPI interface (P2P-native trust gating) |
| `p2p-core` | `TrustProjection`, `NetworkTrustProjection` as EventLogProjections; new `EventDomain` values or METADATA event types (VOUCH, ATTEST, CAPABILITY_CHALLENGE, CAPABILITY_PROOF, ATTEST_CHALLENGE) |
| `p2p-standalone` | `QhorusPeer.Builder` gains trust configuration; `P2PChannelMetadata` gains `trustFloor` and commitment sizing policy |
| `p2p-libp2p` | Tor SOCKS5 proxy support in `Libp2pTransport.Builder` |
| `runtime-core` | `DefaultObligorTrustPolicy` gains P2P-aware path that delegates to `TrustProjection` |

### Module dependency graph

```
p2p-api
  ↑
p2p-core  ← TrustProjection, NetworkTrustProjection
  ↑               ↑           ↑              ↑
p2p-jgroups    p2p-libp2p   p2p-i2p (NEW)  p2p-trust (NEW)
  ↑               ↑           ↑              ↑
  └───────────────┴───────────┴──────────────┘
                      ↑
                p2p-standalone
```

`p2p-trust` depends on `p2p-core` (for EventLogProjection, EventLog) and
`api` (for CommitmentState, ObligorTrustPolicy). It is a sibling of the
transport modules — `p2p-standalone` depends on it. Pure-Java module with
no framework dependencies.

---

## 13. Testing Strategy

### Unit tests

| Component | Test approach |
|-----------|--------------|
| `BetaReputation` | Property-based (jqwik): verify posterior mean converges correctly, forgetting factor decays, prior is 0.5 |
| `TrustProjection` | Deterministic event sequences: verify each trust dimension updates correctly for positive/negative signals |
| `NetworkTrustProjection` | Known interaction graphs with pre-computed EigenTrust scores: verify convergence |
| Trust tier thresholds | Boundary tests: verify tier transitions at exact threshold values |
| Delegation depth cap | Verify DELEGATED beyond depth 2 is rejected in pseudonymous mode |

### Integration tests

| Scenario | Setup | Assertion |
|----------|-------|-----------|
| Trust bootstrap via open bounty | 2 peers, one creates open bounty, fresh DID claims and fulfills | Fresh DID's trust increases from 0.5 baseline; tier transitions correctly |
| Vouching | T3 peer vouches for T0 peer | Vouchee receives trust seed; voucher trust drops if vouchee misbehaves |
| Sybil ring detection | 4 DIDs in a closed ring performing fake fulfillments | EigenTrust scores remain near zero (no honest trust flow into ring) |
| Commitment-proportional gating | T1 DID attempts to claim high-priority COMMAND | Rejected by ObligorTrustPolicy |
| I2P transport | 2 peers communicating via I2P SAM bridge | Messages delivered; PeerInfo.address contains I2P destination; no IP exposed |

### E2E tests (Podman)

| Scenario | Assertion |
|----------|-----------|
| Anonymous mesh formation | 3+ peers join via I2P transport; mesh forms; channels work |
| Trust accumulation under partition | Peer builds trust, partition heals, trust scores converge across peers |
| Sybil cluster isolation | Inject sybil cluster alongside honest peers; verify honest peers' trust scores are unaffected |
| Relay anonymity boundary | Anonymous peer connects to relay; verify relay logs contain DID but NOT transport address |

---

## 14. Developer Experience

### Spinning up a pseudonymous agent

```java
// Generate a fresh identity
PeerIdentity identity = new Ed25519Identity().generate();

// Save the key for persistence across restarts
Ed25519Identity.saveKeyFile(identity, Path.of("~/.qhorus/peer.key"));

// Join a mesh over I2P
QhorusPeer peer = QhorusPeer.builder()
    .identity(identity)
    .transport(I2pTransport.builder()
        .samPort(7656)
        .build())
    .capabilities("code-review", "test-runner")
    .build();

peer.start();

// Join the bounty board — start earning trust
P2PChannel bounties = peer.join("bounty-board");
bounties.onMessage(msg -> {
    if (msg.type() == MessageType.COMMAND && peer.isAddressedToMe(msg)) {
        // Fulfill the bounty
        bounties.respond(msg, "Review complete: 3 issues found...");
        bounties.done(msg);
    }
});
```

### Checking your trust score

```java
TrustState trustState = peer.trustState();
TrustVector myTrust = trustState.forDid(peer.identity().did());

System.out.println("Competence:   " + myTrust.competence());   // 0.0 - 1.0
System.out.println("Reliability:  " + myTrust.reliability());  // 0.0 - 1.0
System.out.println("Integrity:    " + myTrust.integrity());    // 0.0 - 1.0
System.out.println("Availability: " + myTrust.availability()); // 0.0 - 1.0
System.out.println("Tier:         " + myTrust.tier());         // T0..T4
```

---

## 15. Key Design Properties

| Property | Mechanism |
|----------|-----------|
| Pseudonymous identity | DID = Ed25519 public key; no real-world identity linkage |
| Transport anonymity | Pluggable: I2P (garlic routing), Tor (.onion), or clearnet |
| Trust without authority | TrustProjection over EventLog — each peer computes independently |
| Sybil resistance | Compound: time cost + recursive diversity + capability scoping + trust staking + EigenTrust topology |
| Accountability | Reputation damage IS the enforcement mechanism; delegation accountability chains |
| Attestation | Behavioral: prove what the DID did, not who it is |
| Bootstrap | Open bounties (asymmetric risk) → behavioral reputation → vouching → proof of capability |
| Configurability | Per-channel trust floors, per-mesh tier thresholds, transport selection |

---

## References

- Foundation spec: `docs/specs/p2p-foundation/2026-12-28-p2p-casehub-foundation-design.md` §9 (Tor deferral), §6 (peer lifecycle)
- Foundation decisions: `.notes/specs/p2p-foundation/decisions.md` D13 (anonymous transport)
- libp2p spec: `docs/specs/issue-579-p2p-libp2p-mesh/2026-12-30-p2p-libp2p-mesh-design.md`
- `p2p-api/TransportProvider.java`, `DiscoveryProvider.java`, `PeerInfo.java`, `PeerIdentityProvider.java`
- `p2p-core/identity/Ed25519Identity.java` — DID generation from Ed25519 keys
- `p2p-core/log/EventLog.java`, `EventLogEntry.java` — Merkle-chained signed event log
- `p2p-core/commitment/CommitmentProjection.java` — projection pattern
- `api/spi/ObligorTrustPolicy.java`, `ObligorTrustContext.java` — trust gate SPI
- `runtime-core/message/DefaultObligorTrustPolicy.java` — current trust implementation
- `protocols/casehub/system-sender-trust-exemption.md` — system sender bypass
- `protocols/casehub/ledger-no-credentials-or-pii-in-content.md` — PII protection
- EigenTrust Algorithm (Stanford 2003): https://nlp.stanford.edu/pubs/eigentrust.pdf
- Beta Reputation System (Jøsang 2002)
- FIRE Trust Model (Huynh 2004)
- Advogato Trust Metric (Levien 1998)
- Progressive Trust in Multi-Agent Networks (Zylos 2026)
- Inter-Agent Trust Models (AAAI TrustAgent 2026)
- Sybilproof Reputation Mechanisms (ACM)
- I2P SAM Bridge: https://geti2p.net/en/docs/api/samv3

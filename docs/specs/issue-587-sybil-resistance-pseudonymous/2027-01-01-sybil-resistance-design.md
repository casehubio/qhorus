# Sybil Resistance for Pseudonymous Meshes — Design Specification

**Branch:** issue-587-sybil-resistance-pseudonymous
**Date:** 2027-01-01
**Issue:** casehubio/qhorus#587
**Status:** Draft

---

## 1. Problem

Generating an Ed25519 key pair is free. Without resistance, an attacker
creates many DIDs, fulfils trivial commitments on each to build minimal
trust, then uses them to outvote honest peers in BARRIER channels or
flood APPEND channels. Three of five designed sybil resistance mechanisms
are already implemented (capability scoping, vouch staking, EigenTrust
topology). This spec covers the remaining two: requester diversity
weighting and time cost enforcement.

## 2. Scope

### In scope

- Requester diversity weighting in `TrustProjection`
- Time cost via diminishing returns per window
- `SybilConfig` record for per-mesh configurability
- Extended commitment event payload format
- Backward compatibility with existing payload format

### Out of scope

- Proof of work (design spec excluded it)
- Rate limiting by transport address (ineffective over anonymous transport)
- Negative initial trust (T0 gating via `P2PTrustPolicy` handles this)

---

## 3. Extended Payload Format

Commitment events currently use `commitmentId|outcome`. The new format
adds the counterparty DID:

```
commitmentId|outcome|counterpartyDid
```

The counterparty is the other party in the commitment — for a FULFILLED
event emitted by the obligor, the counterparty is the commander who
requested the work.

**Backward compatibility:** If the payload has fewer than 3 pipe-delimited
fields, the counterparty is absent. Events without a counterparty apply
at full trust weight (no diversity discount). This preserves compatibility
with historical event logs.

---

## 4. Requester Diversity Weighting

### Mechanism

`DidTrustRecord` tracks the set of unique counterparties and total
interaction count. When `TrustProjection` processes a commitment event
with a counterparty DID, the trust weight is multiplied by a diversity
factor:

```
diversityFactor = min(1.0, uniqueCounterparties / (totalInteractions * diversityThreshold))
```

Where `diversityThreshold` (default 0.3) is the minimum unique-to-total
ratio for full weight. A DID that interacts exclusively with one
counterparty converges toward zero effective weight as interactions
accumulate. A DID with diverse counterparties earns at full weight.

### Interaction with EigenTrust

Diversity weighting operates at the local trust level — per-event, O(1).
EigenTrust operates at the network level — periodic, O(n² × iterations).
They are complementary:

| Attack | Local diversity catches | EigenTrust catches |
|--------|----------------------|-------------------|
| Farm trust from one counterparty | Yes — ratio drops | No — looks like bilateral trust |
| Sybil ring (A↔B↔C↔D) | Partially — each pair has 1 unique counterparty | Yes — weak subgraph isolated |
| Many sybils, each unique pairing | No — ratio stays high | Yes — cluster has no honest edges |

### Data structures

`DidTrustRecord` gains:

```java
private final Set<String> uniqueCounterparties;  // HashSet
private int totalCounterpartyInteractions;
```

The `uniqueCounterparties` set grows unbounded in theory. In practice,
meshes with millions of DIDs would need a HyperLogLog sketch. For
current scale (hundreds to thousands of DIDs per mesh), a HashSet is
appropriate.

---

## 5. Diminishing Returns Per Time Window

### Mechanism

`DidTrustRecord` tracks trust-earning events within a rolling window.
When events exceed the cap within a single window, additional events
record in `BetaReputation` with zero weight — they are counted as
interactions (incrementing `interactionCount`) but do not move the
trust score.

```java
private long windowStartMs;
private int eventsInWindow;
```

When `TrustProjection` processes a trust-earning event:

1. If `entry.timestamp().physicalMs() >= windowStartMs + windowMs`,
   reset: `windowStartMs = entryMs`, `eventsInWindow = 0`
2. Increment `eventsInWindow`
3. If `eventsInWindow > maxEventsPerWindow`, the trust weight for this
   event is 0.0 (event still counted, no trust movement)

### Interaction with decay

Decay (from `DecayConfig`) and rate limiting are independent. Decay
reduces old evidence over time. Rate limiting prevents new evidence
from accumulating too fast. Together they establish a sustainable
trust velocity: you can't earn faster than the cap, and what you've
earned decays when you're inactive.

---

## 6. SybilConfig

```java
public record SybilConfig(double diversityThreshold,
                           int maxEventsPerWindow,
                           long windowMs) {

    public static final long ONE_DAY_MS = 86_400_000L;

    public static SybilConfig defaults() {
        return new SybilConfig(0.3, 3, ONE_DAY_MS);
    }

    public static SybilConfig disabled() {
        return new SybilConfig(0.0, Integer.MAX_VALUE, Long.MAX_VALUE);
    }
}
```

| Parameter | Default | Meaning |
|-----------|---------|---------|
| `diversityThreshold` | 0.3 | Minimum unique/total ratio for full weight |
| `maxEventsPerWindow` | 3 | Trust-earning events per window before zero-weight |
| `windowMs` | 86,400,000 | Window duration (1 day) |

`SybilConfig.disabled()` turns off both mechanisms — appropriate for
personal meshes where all DIDs belong to the same owner.

### TrustProjection constructor

```java
public TrustProjection(VouchPolicy vouchPolicy,
                       TrustTierConfig tierConfig,
                       DecayConfig decayConfig,
                       SybilConfig sybilConfig)
```

Backward-compatible constructors default to `SybilConfig.disabled()`.

---

## 7. Modified Trust Weight Computation

When `TrustProjection.applyCommitmentEvent()` processes an event:

```
effectiveWeight = baseWeight × diversityFactor × rateFactor

where:
  baseWeight = 1.0 (FULFILLED, FAILED, EXPIRED) or 0.5 (DELEGATED)
  diversityFactor = counterpartyDid present
                    ? min(1.0, uniqueCounterparties / (totalInteractions × threshold))
                    : 1.0
  rateFactor = eventsInWindow <= maxEventsPerWindow ? 1.0 : 0.0
```

The factors compose multiplicatively. A DID with low diversity AND
high rate gets near-zero effective weight. Either factor alone is
sufficient to throttle gaming.

---

## 8. Impact on Existing Tests

The payload format change (`commitmentId|outcome` → `commitmentId|outcome|counterpartyDid`)
is backward compatible — existing tests that omit the third field continue
to work because diversity weighting is only applied when a counterparty
is present. The no-arg `TrustProjection()` constructor defaults to
`SybilConfig.disabled()`, so existing tests are unaffected.

New tests cover:
- Diversity weighting reduces trust for single-counterparty interactions
- Rate limiting caps trust-earning events per window
- Events beyond the cap still count as interactions
- Backward compatibility with 2-field payloads
- `SybilConfig.disabled()` turns off both mechanisms
- Integration: sybil ring with diversity weighting + EigenTrust

---

## References

- `docs/specs/issue-584-tor-pseudonymous-transport/2026-12-30-pseudonymous-transport-design.md` §7 — five sybil resistance mechanisms
- `docs/guides/pseudonymous-trust-model.md` §7 — sybil resistance overview
- `p2p-trust/src/main/java/io/casehub/qhorus/p2p/trust/TrustProjection.java` — payload parsing, event processing
- `p2p-trust/src/main/java/io/casehub/qhorus/p2p/trust/DidTrustRecord.java` — per-DID trust data
- `p2p-trust/src/main/java/io/casehub/qhorus/p2p/trust/NetworkTrustProjection.java` — EigenTrust propagation
- `p2p-trust/src/main/java/io/casehub/qhorus/p2p/trust/DecayConfig.java` — config record pattern
- `.notes/specs/issue-587-sybil-resistance-pseudonymous/decisions.md` — D1-D4
- EigenTrust (Kamvar et al., Stanford 2003)
- Beta Reputation System (Jøsang & Ismail 2002)
- GitHub #587, parent #584

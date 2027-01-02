# Session Handover

## What happened

**Session 8 (2027-01-02):** Built the Level 1 deterministic simulator for P2P mesh testing — Phase 1 of #608.

New `p2p-simulator` module with `SimulatedNetwork` wrapping N `QhorusPeer` instances via `SimulatedTransport` and `SimulatedDiscovery`, connected to an in-memory message bus with controllable delivery. `deliverAll()` flushes gossip synchronously, `partition()/heal()` toggles connectivity, `runAntiEntropy()` syncs diverged peers via the real `AntiEntropyProtocol`.

9 test scenarios (S1.1-S1.9) proving all 9 correctness properties: transport delivery, gossip fan-out, EventLog integrity, causal ordering, anti-entropy convergence, channel lifecycle, commitment lifecycle, trust/condemnation (equivocation detection + sybil diversity), and CRDT collection convergence. 19 tests total, all passing in ~0.1s.

**Key findings:** (1) After partition heals, anti-entropy must run before new gossip works — the EventLog hash chain makes each entry depend on having received every prior one. (2) Equivocation detection requires forking from a mid-chain entry (one with a successor), not the tip — a tip fork is indistinguishable from normal append.

**Previous sessions:** #570 (Phases 1-2), #577 (Phase 3), Session 4 (Phase 4), Session 5 (#578, #571, #581), Session 6 (#584, #591), Session 7 (#586, #587, #588, #607, #605, #606)

## Blocked on

Nothing.

## Next action

1. **#608 Phase 2 — jqwik property-based testing (S1.10-S1.13)** — random operation sequences on random topologies, needs `delay()` and `drop()` on SimulatedNetwork
2. **#608 Phases 3-7** — Level 2 multi-process + Level 3 Podman containers

## References

| Artifact | Path |
|----------|------|
| #608 design spec | `docs/specs/p2p-mesh-e2e-testing/2027-01-02-p2p-mesh-verification-design.md` |
| Phase 1 plan | `.notes/plans/2027-01-02-p2p-simulator-phase1.md` |
| Diary (this session) | `docs/blog/2027-01-02-mdp04-testing-a-mesh-without-the-mesh.md` |
| Trust model guide | `docs/guides/pseudonymous-trust-model.md` |
| Design spec (parent) | `docs/specs/issue-584-tor-pseudonymous-transport/2026-12-30-pseudonymous-transport-design.md` |

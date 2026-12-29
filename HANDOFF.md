# Session Handover

## What happened

**Session 3 (2026-12-29):** Designed and partially implemented P2P Phase 3 (#577) — standalone agent bootstrap. First-principles use case analysis, 14 decisions (D14-D27), standard decision review (2 rounds, all approved), spec written, 6 of 9 implementation tasks complete.

**Key design decisions:** gossip envelope for channel routing (not EventLogEntry change), did:key self-resolution (W3C compliant, base58btc), structured MessagePayload with JCS canonicalization, protocol enforcement in Phase 3 (holistic, not additive), QhorusPeer as parallel API (not ChannelManager adapter).

**Branch:** `issue-577-p2p-standalone`
**Previous sessions:** #570 (Phases 1-2 complete, landed on main)

**What was built (Tasks 1-6):**
- Thread-safe EventLog (ConcurrentHashMap) + PeerLifecycle (AtomicReference<LifecycleState>)
- W3C did:key encoding (base58btc, self-resolving resolvePublicKey)
- `p2p-standalone` Maven module with MessagePayload (JCS canonical), P2PMessage, GossipEnvelope
- Channel-aware GossipAdapter (Map<String, EventLog> routing via envelopes)
- MessageViewProjection + EnhancedCommitmentProjection (event log → API types)
- P2PProtocolEnforcer (AllowedWritersPolicy, MessageTypePolicy, protocol evaluation)

**Rulings during implementation:**
- Projections moved from p2p-core to p2p-standalone (Jackson dependency; p2p-core stays framework-neutral)
- AllowedWritersPolicy logic inlined in P2PProtocolEnforcer (avoids runtime-core CDI dependency)

**Review notes (from wrap review):**
- EnhancedCommitmentProjection does not guard against state regression (terminal → OPEN). Task 7 should check terminal state before applying updates.

## Blocked on

Nothing.

## Next action

1. **Continue #577 — Task 7:** P2PChannel — speech-act API, dispatch flow, subscriptions, commitments
2. **Task 8:** QhorusPeer builder + lifecycle + scheduling + channel management
3. **Task 9:** Integration test — two-peer standalone mesh E2E

## References

| Artifact | Path |
|----------|------|
| Design spec | `docs/specs/p2p-standalone/2026-12-29-p2p-standalone-bootstrap-design.md` |
| Decisions (D14-D27) | `.notes/specs/issue-577-p2p-standalone/decisions.md` |
| Test strategy | `.notes/specs/issue-577-p2p-standalone/test-strategy.md` |
| Implementation plan | `.notes/plans/2026-12-29-p2p-standalone-bootstrap.md` |
| Diary (design) | `docs/blog/2026-12-29-mdp03-the-problems-you-dont-see.md` |
| Foundation spec | `docs/specs/p2p-foundation/2026-12-28-p2p-casehub-foundation-design.md` |
| Foundation decisions (D1-D13) | `.notes/specs/p2p-foundation/decisions.md` |
| Codebase model | `.notes/specs/p2p-foundation/codebase-model.md` |

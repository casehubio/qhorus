# Session Handover

## What happened

**Session 6 (2026-12-30):** Completed two issues across two branches.

**#584 — P2P Phase 8 (Tasks 8-10):** Wired trust into QhorusPeer builder (`trustConfig()`, `defaultTrustFloor()`), maintaining shared TrustState across channels via TrustProjection listener, gating sendCommand via P2PTrustPolicy. Per-channel trust floors via P2PChannelMetadata's trustFloor field. Created p2p-i2p module with I2pTransport and I2pDiscovery wrapping I2P SAM v3 bridge. Added I2P auto-derivation to QhorusPeer.Builder. Updated contributor and consumer guides. Phase 8 is complete.

**#591 — Wire CRDT merge path and collection integration (all 6 tasks):** Semantic-aware CRDT merge in `handleRemoteChange` (LAST_WRITE→LwwRegister, COLLECT→OrSet, APPEND→GSet). Ed25519 signature verification in GossipReplicationStrategy (hash-then-signature ordering, PeerIdentityProvider dependency). Collection tracking via `CollectionBuilder.onBuild()` callback — QhorusPeer maps collections and their strategies. `COLLECTION_CHANGE` dispatcher registration routes by collection name. `collectionRegistry.replayFrom()` added to startup. jqwik property tests for CRDT commutativity/idempotency. Consumer guide updated.

**Key discovery:** Two-layer serialization mismatch — JSON wire format vs CRDT binary format. CRDT merge must happen at the V (domain value) level, not the byte[] (wire) level. Unchecked `(V)` cast needed for COLLECT/APPEND because Java generics can't express "V must be byte[] when semantic is COLLECT".

**Previous sessions:** #570 (Phases 1-2), #577 (Phase 3), Session 4 (Phase 4 Tasks 1-10), Session 5 (#578, #571, #581)

## Blocked on

Nothing.

## Next action

1. **#592 — CollectionRegistry correctness (S/Med)** — next in queue
2. **#593 — GitStore completion (M/High)**
3. **#594 — Security hardening (S/Low)**

## References

| Artifact | Path |
|----------|------|
| #591 design spec | `docs/specs/issue-591-crdt-merge-collection/2026-12-30-crdt-merge-collection-wiring-design.md` |
| #591 implementation plan | `.notes/plans/2026-12-30-crdt-merge-collection-wiring.md` |
| #591 test strategy | `.notes/specs/issue-591-crdt-merge-collection/test-strategy.md` |
| #591 decisions | `.notes/specs/issue-591-crdt-merge-collection/decisions.md` |
| Diary (this session) | `docs/blog/2026-12-30-mdp04-two-formats-walk-into-a-merge.md` |
| Pseudonymous trust model | `docs/specs/issue-584-tor-pseudonymous-transport/2026-12-30-pseudonymous-transport-design.md` |

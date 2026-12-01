# Session Handover

## What happened

Completed issue #550 — configurable governance act extraction policy per channel.

Three changes landed on main:
- **Enum expansion:** `GovernanceExtractionLayer` gains `CORPUS_MATCH` and `NLP_AUDIT` values. NLP_AUDIT is enum-only (behavior deferred — needs LLM verification SPI).
- **CORPUS_MATCH tag-upgrade:** When enabled on a channel, `GovernanceActDetector` upgrades matched results to source `governance:corpus` with score 1.0 (same matching call, different confidence interpretation). Advisory contract unchanged.
- **First-class YAML property:** `ChannelConfig.governanceLayers()` mapped by `ChannelConfigBootstrap` to `policyOverrides` with drift detection. Merges correctly with other `policyOverrides` in the same YAML block.

Code review caught and fixed a false drift warning bug: when both `governanceLayers` and `policyOverrides` were declared in YAML, the drift comparison used the raw `policyOverrides` (without governance-layers key) against the persisted channel (which had the merged key). Fix: build the same merged map in `detectDrift` as in `toRequest`. Six new bootstrap unit tests cover the merge and drift paths.

## Decisions

- CORPUS_MATCH uses tag-upgrade pattern (not separate matching call) because the `UnifiedTemplateRegistry` matching is already deterministic — no LLM inference to shortcut. When NLP_DETECT gets LLM capabilities, the branch naturally splits.
- `governanceLayers` maps to `policyOverrides` (no DB migration) with first-class YAML property for ergonomics. Follows the same pattern as `protocols`, `enforcementMode`, etc.

## Blockers

None.

## Next action

Next queue item is #557 (corpus expansion tooling). Fresh session recommended — needs its own design cycle.

## References

| Artifact | Path |
|----------|------|
| Design spec | `docs/specs/issue-550-configurable-governance-extraction-policy/2026-11-30-configurable-governance-extraction-policy-design.md` |
| Decisions | `specs/issue-550-configurable-governance-extraction-policy/decisions.md` |
| Plan | `plans/2026-11-30-corpus-match-and-yaml-config.md` |
| Blog | `docs/blog/2026-11-30-mdp05-governance-extraction-policy.md` |

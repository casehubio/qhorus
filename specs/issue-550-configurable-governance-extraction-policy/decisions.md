## D1: CORPUS_MATCH layer behavior — tag upgrade pattern

**Choice:** Tag upgrade — same `matchingService.match()` call, but when CORPUS_MATCH is enabled on the channel, the matched result gets source `governance:corpus` and score 1.0 (deterministic confidence) instead of `governance:detect` with the natural regex score.
**Alternatives:**
- Separate call, shared result — both CORPUS_MATCH and NLP_DETECT call matchingService.match() independently, producing two advisories. Clearer advisory separation but wastes computation on duplicate matching.
- Structural matching seam — CORPUS_MATCH calls matchStructural() as a distinct code path. Same result today but premature abstraction for a divergence that doesn't exist yet.
**Rationale:** The matching IS the same call today — `UnifiedTemplateRegistry.match()` is deterministic regex/structural matching, not LLM inference. Pretending there are two distinct matching strategies adds complexity without semantic value. When NLP_DETECT eventually gets LLM capabilities, the tag-upgrade logic naturally splits into a separate call path without changing the advisory contract.
**Trade-offs:** When NLP_DETECT gets LLM inference, this code needs to be refactored to call two different matching strategies. The refactoring is straightforward (split the tag-upgrade branch into a separate call) but it is a change.
**Sources:** `runtime-core/.../GovernanceActDetector.java:56-71` — current detection flow; `runtime-core/.../GovernanceActMatchingService.java:25-62` — matching service delegates to UnifiedTemplateRegistry; issue #550 — CORPUS_MATCH description
**Exploration:** quick
**Status:** captured

## D2: First-class governance-layers YAML property

**Choice:** Add `Optional<List<GovernanceExtractionLayer>> governanceLayers()` to `QhorusConfig.ChannelConfig`. `ChannelConfigBootstrap` maps it to `policyOverrides` key `governance-layers` via `GovernanceExtractionLayer.toCsv()`. Drift detection compares the declared value against `GovernanceLayerResolver.resolve(channel)`.
**Alternatives:**
- Keep policyOverrides only — users write `policy-overrides.governance-layers: MCP_STRUCTURED,CORPUS_MATCH` in YAML. Already works, no code needed, but inconsistent with other channel properties (protocols, enforcementMode, etc.) which have first-class properties.
**Rationale:** Every other channel policy property (protocols, enforcementMode, enforcementExclusions, participationPolicy) has a first-class ChannelConfig property. Governance layers should follow the same pattern for YAML ergonomics and consistency. The bootstrap maps it to policyOverrides internally — no DB migration needed.
**Trade-offs:** Adds a few lines to ChannelConfig, ChannelConfigBootstrap, and drift detection. Minimal cost for consistency.
**Sources:** `runtime-core/.../config/QhorusConfig.java:47-104` — existing ChannelConfig properties; `runtime/.../channel/ChannelConfigBootstrap.java:66-87` — toRequest mapping; issue #550 — YAML config example
**Exploration:** quick
**Status:** captured

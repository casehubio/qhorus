# Session Handover

## What happened

Completed the full design cycle for issue #557 — corpus expansion tooling.

**Artifacts produced:**
- **Design spec** (3-round standard review, 20 issues resolved): `docs/specs/issue-557-corpus-expansion-tooling/2026-12-01-corpus-expansion-tooling-design.md`
- **9 decisions** (light review, 5 revised): `specs/issue-557-corpus-expansion-tooling/decisions.md`
- **Implementation plan** (7 tasks, 4 batches): `plans/2026-12-01-corpus-expansion-tooling.md`
- **Diary entry**: `docs/blog/2026-12-01-mdp06-closing-the-governance-feedback-loop.md`

## Key design decisions

1. **Sentinel marker** — `GovernanceActDetector` writes `governance:unmatched` for the Unmatched case. Flows through existing `populateTemplateMatch()`. Query: `WHERE template_namespace = 'governance:unmatched'`.
2. **DB as durable store** — approved candidates persist in `CorpusCandidateStore` (SPI). YAML stays bootstrap-only. Hot-load via `replaceOrRegister()` on approval. Startup loads both.
3. **Catalogue registration** — approval must register `GovernanceActTemplate` in `GovernanceActCatalogue` for new templates/namespaces (otherwise invisible to `resolveNamespaces()`).
4. **Differentiated gates** — PATTERN needs validation only; TEMPLATE needs validation + confirmation; NAMESPACE needs validation + confirmation + rationale.
5. **Deactivation cascade** — last pattern → remove template + deregister catalogue; last template → deregister namespace.
6. **Module split** — core tooling in runtime-core/runtime; LLM-backed `VariationSeeder` in optional `corpus-llm/` module.
7. **Validation uses temporary registry** — `CorpusQualityHarness` evaluates against a clone with candidates pre-registered.
8. **Batch approval re-validates incrementally** — catches inter-candidate collisions. Per-candidate `REQUIRES_NEW`.
9. **PatternDiscriminator filter** — candidates must pass `hasLiteralAnchor()`.

## Blockers

**Playbook orchestration gap.** The spec designs MCP tools for agent-driven composition (individual tool calls), but the primary automation path should be playbook-based. Playbooks run on a serverless workflow engine — durable, reliable, consistent. `@McpDomain` annotations generate playbook step shapes (not just MCP tool schemas), and the platform has annotations specifically to make the YAML succinct and attractive. The next session must:
1. Study the platform annotations that shape playbook YAML generation from `@McpDomain`
2. Redesign the tool interface annotations to produce clean playbook step definitions
3. Design the governance expansion playbook YAML (the full pipeline as a single playbook)
4. Understand how the workflow engine executes steps — durability, retry, compensation

This is a spec-level gap, not a plan-level gap. The tool signatures may be correct but the annotation strategy needs rework before implementation.

## Next action

Execute the implementation plan — 7 tasks across 4 batches. Start with Batch 1 Task 1 (API types and store SPI). The plan has full code blocks for every step.

## References

| Artifact | Path |
|----------|------|
| Design spec | `docs/specs/issue-557-corpus-expansion-tooling/2026-12-01-corpus-expansion-tooling-design.md` |
| Decisions | `specs/issue-557-corpus-expansion-tooling/decisions.md` |
| Plan | `plans/2026-12-01-corpus-expansion-tooling.md` |
| Diary | `docs/blog/2026-12-01-mdp06-closing-the-governance-feedback-loop.md` |
| Pipeline state | `specs/issue-557-corpus-expansion-tooling/pipeline.state` |

# Session Handover

## What happened

Designed and implemented #559 — playbook step shapes for qhorus MCP tools. All 151 `@PlatformQuery`/`@PlatformMutation` methods across 9 `@McpDomain` interfaces annotated with `@GeneratePlugin` to generate first-class named playbook steps (`qhorus.create-channel`, `qhorus.dispatch-message`, etc.).

**Branch:** `issue-559-playbook-step-shapes-mcp-tools`

**Key numbers:** 151 methods annotated, 22 excluded (diagnostic tools), 129 active playbook steps, 47 subject parameter mismatches caught and fixed in code review.

**What was built:**
- `@GeneratePlugin` annotations on all 9 domain interfaces (ChannelsApi, MessagingApi, AgentsApi, AuditApi, DataApi, GovernanceApi, ComplianceApi, CorpusExpansionMcpService, MeshApi)
- `examples/playbook-steps/` test module — `PlaybookStepShapeTest` validates step registration, exclusions, and name overrides
- Design spec, decisions (8), implementation plan
- Platform dependency filed: casehubio/platform#1033

**Key decisions:**
- Step names: `qhorus.kebab-case` (single namespace prefix)
- AgentsApi `register`/`deregister` → explicit `qhorus.register-agent`/`qhorus.deregister-agent`
- Exclusion heuristic: "would a playbook author use this in a pipeline?"
- DTO-wrapper methods have no `subject` attribute

## Blocked on

casehubio/platform#1033 — `McpStepCatalogWiring` must be enhanced to read `@GeneratePlugin` annotations for name, subject, exclude, and return type reflection for outputs.

## Next action

After platform#1033 lands:
1. Run `mvn test -pl examples/playbook-steps -am` to validate end-to-end
2. Land via work-end

## References

| Artifact | Path |
|----------|------|
| Design spec | `docs/specs/issue-559-playbook-step-shapes-mcp-tools/2026-12-01-playbook-step-shapes-design.md` |
| Decisions | `specs/issue-559-playbook-step-shapes-mcp-tools/decisions.md` |
| Plan | `plans/2026-12-01-playbook-step-shapes.md` |
| Diary | `docs/blog/2026-12-01-MP01-playbook-step-shapes.md` |
| Platform issue | casehubio/platform#1033 |

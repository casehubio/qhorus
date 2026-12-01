## D1: First-class named steps via @GeneratePlugin

**Choice:** Use `@GeneratePlugin` on each `@Tool` method to generate domain-specific step types (e.g. `qhorus.create-channel:`) with declared outputs for piping. Playbooks look like domain DSL, not generic mcp-call.
**Alternatives:**
- Enhanced mcp-call shapes — keep mcp-call binding, improve Declaration metadata only. Less invasive but doesn't produce a domain DSL.
- Both phased — @GeneratePlugin for pipeline chains, enhanced mcp-call for query tail. Splits the surface unnecessarily.
**Rationale:** Maximum control over step shapes. Each tool's playbook representation is explicitly declared and auditable.
**Trade-offs:** 147 methods to annotate, but parallelizable via subagents per domain.
**Sources:** `McpStepCatalogWiring.java`, `@GeneratePlugin` annotation, platform playbook infrastructure
**Exploration:** quick
**Status:** captured

## D2: @GeneratePlugin per method (not convention-based)

**Choice:** Explicit `@GeneratePlugin` annotation on each of the 147 `@Tool` methods, rather than extending `@McpDomain` with convention-based derivation.
**Alternatives:**
- Extend @McpDomain + convention — add step-shape attributes to @McpDomain, derive from convention, annotate exceptions only. Less work but less explicit.
- New @StepShape annotation — clean separation but adds yet another annotation type.
**Rationale:** Per-method annotation gives precise control over each step's name, description, exclusion, and subject. Convention-based approaches hide the mapping.
**Trade-offs:** More annotation work but no ambiguity about which tools are playbook-ready.
**Sources:** `@GeneratePlugin` in `mcp-api/`
**Exploration:** quick
**Status:** captured

## D3: All 147 tools annotated

**Choice:** Every tool across all 9 domains gets a `@GeneratePlugin` annotation. Comprehensive scope.
**Alternatives:**
- Pipeline chains first (~40-50 tools) — focus on natural chains, leave query tools for later.
- One domain as exemplar — fully annotate CorpusExpansionMcpService (9 tools) as reference.
**Rationale:** Complete coverage means the step catalog is authoritative. Execution parallelizable via subagents (one per domain after establishing the pattern).
**Trade-offs:** Large scope but divisible.
**Sources:** Issue #559 description
**Exploration:** quick
**Status:** captured

## D4: Step naming convention — qhorus.kebab-case

**Choice:** Step names use dot-namespaced kebab-case: `qhorus.create-channel`, `qhorus.dispatch-message`, etc.
**Alternatives:**
- qhorus/create-channel — slash-namespaced like @McpDomain value. Conflicts with YAML key parsing.
- channels.create — sub-domain grouped. Loses qhorus prefix.
- qhorus.channels.create — full hierarchy. More explicit but verbose.
**Rationale:** Reads like a domain DSL. Single namespace prefix keeps step names scannable.
**Trade-offs:** Loses sub-domain grouping (channels vs messaging vs agents) in the name, but the domain is still available via the Definition.domain field.
**Sources:** Platform playbook YAML conventions
**Exploration:** quick
**Status:** captured

## D5: Output schemas via return type reflection

**Choice:** `McpStepCatalogWiring.buildDeclaration()` inspects return types via reflection to auto-generate output Parameter maps. `@GeneratePlugin` can override with explicit output names.
**Alternatives:**
- Manual output declaration only — each annotation explicitly lists output fields. No reflection. More work, no magic.
- Convention-based — mutations output {id, name, status}, queries output {items, count}. Apply convention first, override via annotation.
**Rationale:** Return types are already available via `OperationDescriptor.method()`. Record components map naturally to output Parameters. Avoids manual duplication.
**Trade-offs:** Relies on well-typed return values. String returns produce generic `{result}` outputs.
**Sources:** `OperationDescriptor.method()`, `McpStepCatalogWiring`
**Exploration:** quick
**Depends on:** D1 (first-class steps require output declarations for piping)
**Status:** captured

## D6: Exclude diagnostic/introspection tools

**Choice:** Use `@GeneratePlugin(exclude=true)` on pure diagnostic tools to keep the playbook step surface focused.
**Alternatives:**
- Include everything — all 147 tools become steps. Complete but cluttered.
- Capability-based filtering — group by capability tag, playbooks import selectively.
**Rationale:** Diagnostic tools (get_routing_candidates, get_channel_enforcement, etc.) are useful for ad-hoc MCP queries but clutter the step catalog.
**Trade-offs:** Some tools invisible in playbooks. Can always remove exclude=true later.
**Sources:** Issue #559 description
**Exploration:** quick
**Status:** captured

## D7: Runnable playbook tests

**Choice:** Write actual .playbook.yaml files in a test module that compile and run against H2 backend. Proves step shapes work end-to-end.
**Alternatives:**
- Spec examples only — YAML examples in docs. Validates design but doesn't prove execution.
- Both — doc examples plus a small test module for key pipelines.
**Rationale:** Runnable tests catch step shape regressions and validate piping between steps.
**Trade-offs:** Requires test infrastructure (playbook runner + H2 + mock services).
**Sources:** Platform playbook test catalog pattern
**Exploration:** quick
**Status:** captured

## D8: Platform enhancement for McpStepCatalogWiring

**Choice:** Enhance `McpStepCatalogWiring` in casehub-platform to read `@GeneratePlugin`, reflect return types for outputs, and apply naming conventions. Created as casehubio/platform#1033.
**Alternatives:**
- Qhorus-local step catalog — create a qhorus-specific `QhorusStepCatalog` CDI bean. No platform changes but duplicates bridge logic.
- Hybrid — platform convention + qhorus overrides. Less annotation but harder to audit.
**Rationale:** Platform change benefits all @McpDomain consumers (engine, ops, neocortex). Single bridge, no duplication.
**Trade-offs:** Requires platform release before qhorus can use the enhanced wiring. Dependency on casehubio/platform#1033.
**Sources:** `McpStepCatalogWiring.java`, `McpToolSource.java`
**Exploration:** quick
**Depends on:** D1 (first-class steps), D5 (output reflection)
**Status:** captured

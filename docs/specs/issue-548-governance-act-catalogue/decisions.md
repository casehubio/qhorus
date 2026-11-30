# Decisions — #548 Governance Act Template Catalogue

## D1: Catalogue structure

**Choice:** `GovernanceActCatalogue` interface in `api/governance/` with lookup methods (`findByQualifiedName`, `findByNamespace`, `findByApplicableType`). `DefaultGovernanceActCatalogue` in runtime seeded from `BuiltInGovernanceActs`, extensible via CDI.
**Alternatives:**
- Platform `UnifiedTemplateRegistry` directly — premature coupling; governance semantics (applicable types, field optionality) don't map to matching-focused platform types
- Static constants only (extend `BuiltInGovernanceActs.ALL`) — downstream issues (#552, #553) immediately need runtime lookup
**Rationale:** Follows `ProtocolRegistry` pattern. Keeps api/ clean of platform deps. Bridge to platform template-registry happens in #552/#553 when matching patterns are needed.
**Trade-offs:** Two registries eventually (governance catalogue + platform template registry) — but they serve different purposes (semantics vs matching).
**Sources:** `ProtocolRegistry.java` (runtime-core), `UnifiedTemplateRegistry.java` (platform), `GovernanceActTemplate.java` (api)
**Exploration:** quick
**Status:** captured

## D2: Template set

**Choice:** All 8 new templates: completion_report, review_request, escalation, proposal, rejection, delegation, implicit_commitment, implicit_agreement. Total catalogue: 11 templates (3 existing + 8 new).
**Alternatives:**
- Defer implicit_* to #553 — but they define what can be detected, not detection itself
- Smaller initial set — but downstream corpus work (#552) needs the full catalogue
**Rationale:** The catalogue defines governance semantics. implicit_* templates have empty applicableTypes (not tied to specific speech acts) but are valid catalogue entries.
**Trade-offs:** None significant — templates are pure data with no runtime cost.
**Sources:** Issue #548 candidate list, existing BuiltInGovernanceActs (vote, approval, assignment)
**Exploration:** quick
**Status:** captured

## D3: Catalogue mutability

**Choice:** Mutable at runtime with `register`/`deregister`. Thread-safe `ConcurrentHashMap` in default impl. Built-ins protected from deregistration.
**Alternatives:**
- Immutable after startup, CDI-only extension — LLMs can't dynamically add templates
- Layered (immutable built-ins + per-channel overrides) — adds channel-scoped complexity prematurely
**Rationale:** LLMs may define their own governance acts to detect. Runtime registration is the simplest path. Built-in protection prevents accidental removal of core templates. Follows `UnifiedTemplateRegistry.register()` precedent.
**Trade-offs:** Mutable state needs thread safety — ConcurrentHashMap handles this. No persistence yet (registered templates lost on restart) — acceptable for now; JPA-backed store is a future concern.
**Sources:** `UnifiedTemplateRegistry.register()` (platform), `ProtocolResolver` SPI pattern (qhorus)
**Exploration:** quick
**Status:** captured

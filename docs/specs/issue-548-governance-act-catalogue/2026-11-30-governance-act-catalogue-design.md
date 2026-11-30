# Governance Act Template Catalogue — Design Spec

**Issue:** casehubio/qhorus#548
**Branch:** `issue-548-governance-act-catalogue`
**Date:** 2026-11-30

## Summary

Extend the governance act template catalogue from 3 built-in templates to 11, and add a `GovernanceActCatalogue` interface with runtime lookup and registration. The catalogue defines governance semantics (what can be detected); extraction strategies (how to detect it) are downstream (#552, #553).

## Architecture

### New types in `api/governance/`

**`GovernanceActCatalogue`** — lookup and registration interface:

```java
public interface GovernanceActCatalogue {
    Optional<GovernanceActTemplate> findByQualifiedName(String qualifiedName);
    List<GovernanceActTemplate> findByNamespace(String namespace);
    List<GovernanceActTemplate> findByApplicableType(MessageType type);
    List<GovernanceActTemplate> all();
    void register(GovernanceActTemplate template);
    boolean deregister(String qualifiedName);
}
```

- `qualifiedName` = `namespace + ":" + name` (e.g. `governance:review:vote`)
- `findByApplicableType` returns templates whose `applicableTypes` contains the given type; templates with empty `applicableTypes` (implicit templates) are excluded
- `register` throws `IllegalArgumentException` if a template with the same qualified name exists
- `deregister` returns false if the qualified name doesn't exist; throws `IllegalStateException` for built-in templates

**`GovernanceActTemplate.qualifiedName()`** — convenience method returning `namespace + ":" + name`.

### New type in `runtime-core/governance/`

**`DefaultGovernanceActCatalogue`** — `@ApplicationScoped` implementation:

- Seeded from `BuiltInGovernanceActs.ALL` at construction
- `ConcurrentHashMap<String, GovernanceActTemplate>` keyed by qualified name
- Built-in qualified names tracked in an unmodifiable `Set<String>` for deregistration protection
- Thread-safe for concurrent `register`/`deregister`/lookup
- CDI wrapper in `runtime/cdi/` (follows `CdiCausalGraphService` pattern)

### Extended template set

**Existing (from #551):**

| Qualified Name | Required Fields | Optional Fields | Applicable Types |
|---|---|---|---|
| `governance:review:vote` | decision | subject, rationale | DONE, RESPONSE |
| `governance:review:approval` | item | reason, conditions | DONE, RESPONSE |
| `governance:task:assignment` | task | assignee, deadline | COMMAND |

**New:**

| Qualified Name | Required Fields | Optional Fields | Applicable Types |
|---|---|---|---|
| `governance:task:completion_report` | task, outcome | evidence | DONE |
| `governance:review:review_request` | artifact, scope | criteria | QUERY |
| `governance:escalation:escalation` | issue, level | reason | COMMAND |
| `governance:negotiation:proposal` | action, justification | deadline, alternatives | PROPOSE |
| `governance:review:rejection` | reason | alternative_suggested, scope | DECLINE |
| `governance:task:delegation` | task, delegate | context, constraints | HANDOFF |
| `governance:implicit:implicit_commitment` | action | deadline, subject | *(empty)* |
| `governance:implicit:implicit_agreement` | topic | scope | *(empty)* |

All fields are `FieldType.STRING` for now — richer types (BOOLEAN, NUMBER, temporal) are a natural evolution when extraction strategies need them.

### Module placement

| Type | Module | Package |
|---|---|---|
| `GovernanceActCatalogue` | api | `io.casehub.qhorus.api.governance` |
| `GovernanceActTemplate.qualifiedName()` | api | `io.casehub.qhorus.api.governance` |
| `DefaultGovernanceActCatalogue` | runtime-core | `io.casehub.qhorus.runtime.governance` |
| `CdiGovernanceActCatalogue` | runtime/cdi | `io.casehub.qhorus.runtime.cdi` |
| Extended `BuiltInGovernanceActs` | api | `io.casehub.qhorus.api.governance` |

## Testing

- **`GovernanceActCatalogueTest`** (CDI-free, in runtime-core test) — lookup by qualified name, namespace, applicable type; register/deregister; built-in protection; thread safety (concurrent register from multiple threads)
- **`BuiltInGovernanceActsTest`** (existing, extended) — verify all 11 templates, no duplicate qualified names, all required fields non-empty
- **`GovernanceActTemplateTest`** (existing, extended) — verify `qualifiedName()` returns `namespace:name`

## What this does NOT include

- **Matching patterns / variation corpus** — #552
- **Wiring to dispatch pipeline** — #553
- **Platform template-registry bridge** — deferred to when matching is needed
- **Persistence of custom templates** — in-memory only for now
- **MCP tools for registration** — natural follow-on but not in scope

## References

- `ProtocolRegistry.java` (runtime-core) — registry pattern precedent
- `UnifiedTemplateRegistry.java` (platform) — runtime registration precedent
- `GovernanceActTemplate.java` (api) — existing template record from #551
- `BuiltInGovernanceActs.java` (api) — existing built-in templates from #551
- casehubio/qhorus#551 — initial templates
- casehubio/qhorus#546 — ledger template match fields
- casehubio/qhorus#552 — downstream: variation corpus
- casehubio/qhorus#553 — downstream: NLP_DETECT wiring

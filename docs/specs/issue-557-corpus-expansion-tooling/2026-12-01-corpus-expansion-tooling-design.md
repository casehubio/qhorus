# Corpus Expansion Tooling — Design Spec

**Issue:** casehubio/qhorus#557
**Date:** 2026-12-01
**Branch:** `issue-557-corpus-expansion-tooling`
**Decisions:** `specs/issue-557-corpus-expansion-tooling/decisions.md` (D1–D9)

## 1. Summary

Build a hybrid operator/agent workflow for systematically expanding the governance act corpus. The pipeline discovers unmatched messages from the normative ledger, suggests template assignments, generates candidate patterns (optionally via LLM), validates candidates against the existing corpus for collisions and quality, stages candidates in a persistent review queue, and applies approved patterns to the live registry with full audit trail. Each stage is a fine-grained MCP tool designed for composability — agents can automate the full pipeline via playbooks, while humans can use individual tools for surgical review. (D1)

## 2. Architecture

### Pipeline

```
discover ──→ suggest ──→ generate ──→ validate ──→ stage ──→ approve
    │            │            │            │           │          │
    │            │            │            │           │          ├─ hot-load: InMemoryTemplateRegistry.replaceOrRegister()
    │            │            │            │           │          └─ persist: CorpusCandidateStore (DB, status=APPROVED)
    │            │            │            │           │
    │            │            │            │           └─ CorpusCandidateStore.put(status=STAGED)
    │            │            │            │
    │            │            │            └─ CollisionDetector + CorpusQualityHarness
    │            │            │
    │            │            └─ LLM-backed VariationSeeder (optional corpus-llm/ module)
    │            │
    │            └─ GovernanceActMatchingService.match() → matched, near-miss (future), or new template proposal
    │
    └─ ledger query: template_namespace = 'governance:unmatched'
```

### Module Layout

| Location | Artifact | Notes |
|----------|----------|-------|
| `api/governance/CandidateStatus.java` | `enum: STAGED, APPROVED, REJECTED, DEACTIVATED` | Lifecycle states (D9) |
| `api/governance/CandidateType.java` | `enum: PATTERN, TEMPLATE, NAMESPACE` | Differentiated approval gates (D3) |
| `api/governance/CorpusCandidate.java` | Domain record | Immutable DTO |
| `api/store/CorpusCandidateStore.java` | Store SPI | Standard qhorus store pattern |
| `runtime-core/governance/CorpusExpansionService.java` | Discovery + staging POJO | CDI-free; takes `GovernanceMatchReader` (not `MessageLedgerEntryRepository`) |
| `runtime-core/governance/CorpusCandidateValidator.java` | Validation POJO | Wraps CollisionDetector + CorpusQualityHarness |
| `runtime-core/governance/CorpusApprovalService.java` | Approval + hot-load POJO | Wraps registry mutation + DB persist |
| `runtime/governance/CorpusCandidateEntity.java` | JPA entity | qhorus named PU |
| `runtime/governance/JpaCorpusCandidateStore.java` | JPA store impl | Tenancy-filtered via CurrentPrincipal |
| `runtime/governance/GovernanceCorpusBootstrap.java` | Augmented startup | Existing file — adds DB candidate loading |
| `runtime/cdi/CdiCorpusExpansionService.java` | CDI wrapper | @ApplicationScoped, extends runtime-core POJO |
| `runtime/cdi/CdiCorpusCandidateValidator.java` | CDI wrapper | @ApplicationScoped |
| `runtime/cdi/CdiCorpusApprovalService.java` | CDI wrapper | @ApplicationScoped |
| `persistence-memory/InMemoryCorpusCandidateStore.java` | InMemory store impl | @Alternative @Priority(1) |
| `corpus-llm/LlmVariationSeeder.java` | LLM-backed VariationSeeder | Optional module, classpath-activated (D7) |
| `graphql/governance/CorpusExpansionMcpService.java` | `@McpDomain("qhorus/corpus-expansion")` | MCP tool surface (D1) |

## 3. Sentinel Marker for Unmatched Messages

**Problem:** `MessageLedgerEntry.templateNamespace` is NULL for multiple reasons — EVENTs (detection never runs), blank content (guard clause skips), disabled matching, and genuinely unmatched messages. A `WHERE template_namespace IS NULL` query produces massive false positives. (D2)

**Solution:** `GovernanceActDetector` emits a sentinel advisory for the `Unmatched` case:

```java
// In GovernanceActDetector.detect(), replace the empty Unmatched branch:
case GovernanceActMatch.Unmatched u -> advisories.add(unmatchedAdvisory(content));
```

```java
private static final String UNMATCHED_NAMESPACE = "governance:unmatched";

private DispatchAdvisory unmatchedAdvisory(String content) {
    return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
            "No governance act template matched",
            Map.of("template_namespace", UNMATCHED_NAMESPACE,
                   "template_name", "unmatched",
                   "template_score", 0.0),
            SuggestedAction.LOG);
}
```

**How it flows through:** `LedgerWriteService.populateTemplateMatch()` already scans advisories for evidence maps containing a `template_name` key (line 485 of `LedgerWriteService.java`). The sentinel advisory uses the same evidence key convention — `template_namespace`, `template_name`, `template_score` — so `populateTemplateMatch` picks it up automatically. The ledger entry gets `templateNamespace = "governance:unmatched"` and `templateName = "unmatched"`.

**Discovery query:** `GovernanceMatchReader.findUnmatchedMessages(channelId, afterEntryId, limit, tenancyId)` — `WHERE template_namespace = 'governance:unmatched'`. Precise, zero false positives. The `GovernanceMatchReader` interface (in `api/governance/`) is extended with this method; `JpaGovernanceMatchReader` (in `runtime/`) implements it via `MessageLedgerEntryRepository`. This follows the established reader pattern (cf. `CommitmentReader`) and keeps `CorpusExpansionService` in `runtime-core/` with no dependency on `runtime/`.

**Content deduplication:** The discovery service deduplicates results by normalised content (lowercase, whitespace-collapsed) to surface unique unmatched phrasings rather than repeated occurrences of the same message.

## 4. CorpusCandidate Entity and Store

### Domain Record (api/)

```java
public record CorpusCandidate(
    UUID id,
    String namespace,          // e.g. "governance:task"
    String templateName,       // e.g. "assignment"
    String pattern,            // e.g. "${assignee}, please handle ${task} by ${deadline}"
    CandidateType candidateType, // PATTERN, TEMPLATE, or NAMESPACE
    CandidateStatus status,    // STAGED, APPROVED, REJECTED, DEACTIVATED
    String variables,          // JSON: {"task": {"type": "string"}, ...} — nullable
    List<MessageType> applicableTypes, // which speech act types this template applies to — empty = all
    Long sourceMessageId,      // ledger entry ID that triggered this — nullable
    String createdBy,
    String reviewedBy,         // nullable
    String rejectionReason,    // nullable — set on REJECTED
    String tenancyId,
    Instant createdAt,
    Instant reviewedAt         // nullable — set on APPROVED/REJECTED/DEACTIVATED
) {}
```

**`variables` JSON schema** (same convention as corpus YAML `variables` block):

```json
{
  "task": {"type": "string"},
  "assignee": {"type": "string", "required": false},
  "priority": {"type": "enum", "values": ["low", "medium", "high"]}
}
```

Deserialized to `Map<String, VariableConstraint>` by `CorpusCandidateValidator` using the same parsing logic as `CorpusLoader.parseVariableConstraint()`: `type: "string"` → `VariableConstraint.string()`, `type: "enum"` + `values` → `VariableConstraint.enumOf(...)`, `required: false` → `.optional()`.

### Store SPI (api/store/)

```java
public interface CorpusCandidateStore {
    CorpusCandidate put(CorpusCandidate candidate);
    Optional<CorpusCandidate> find(UUID id);
    List<CorpusCandidate> findByStatus(CandidateStatus status);
    List<CorpusCandidate> findByNamespace(String namespace);
    List<CorpusCandidate> findByNamespaceAndStatus(String namespace, CandidateStatus status);
    List<CorpusCandidate> findApproved();
    void delete(UUID id);
}
```

JPA impl in `runtime/governance/JpaCorpusCandidateStore.java` — tenancy-filtered via `CurrentPrincipal`. InMemory impl in `persistence-memory/InMemoryCorpusCandidateStore.java` — `@Alternative @Priority(1)`.

### Migration V63

```sql
CREATE TABLE corpus_candidate (
    id              UUID PRIMARY KEY,
    namespace       VARCHAR(255) NOT NULL,
    template_name   VARCHAR(255) NOT NULL,
    pattern         TEXT NOT NULL,
    candidate_type  VARCHAR(20)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    variables       TEXT,
    applicable_types VARCHAR(255), -- comma-separated MessageType names; NULL = all types
    source_message_id BIGINT,
    created_by      VARCHAR(255) NOT NULL,
    reviewed_by     VARCHAR(255),
    rejection_reason TEXT,
    tenancy_id      VARCHAR(255) NOT NULL DEFAULT 'default',
    created_at      TIMESTAMP    NOT NULL,
    reviewed_at     TIMESTAMP
);

CREATE INDEX idx_cc_status ON corpus_candidate(status);
CREATE INDEX idx_cc_namespace ON corpus_candidate(namespace);
CREATE INDEX idx_cc_namespace_status ON corpus_candidate(namespace, status);
```

## 5. MCP Tool Surface

Separate `@McpDomain(value = "qhorus/corpus-expansion", app = "qhorus", summary = "Governance corpus expansion — discover, generate, validate, stage, approve patterns")`.

All tools gated by `casehub.qhorus.corpus-expansion.enabled` (default `true`).

### Discovery

| Tool | Type | Signature |
|------|------|-----------|
| `list_unmatched_messages` | `@PlatformQuery` | `(Optional<UUID> channelId, Optional<Long> afterEntryId, Optional<Integer> limit)` → `List<UnmatchedMessage>` |

`UnmatchedMessage` record: `(Long entryId, String content, String messageType, UUID channelId, String sender, Instant occurredAt, int occurrenceCount)`. Results deduped by normalised content, ordered by occurrence count descending. `occurrenceCount` is the number of ledger entries with the same normalised content — surfaces the most common unmatched phrasings first.

### Suggestion

| Tool | Type | Signature |
|------|------|-----------|
| `suggest_template` | `@PlatformQuery` | `(String content, Optional<String> messageType)` → `TemplateSuggestion` |

`TemplateSuggestion` record: `(String outcome, String namespace, String templateName, String suggestedFormat, double score)`. Delegates to `GovernanceActMatchingService.match(content, messageType)`:

- `GovernanceActMatch.Matched` → outcome `"matched"` (content already matches a template — no expansion needed).
- `GovernanceActMatch.NearMiss` → outcome `"near_miss"` (existing template almost matched — `namespace` and `templateName` refer to the near-miss target). **Note:** `InMemoryTemplateRegistry` does not currently produce `TemplateMatch.NearMiss`; this outcome is reserved for a future NLP/adaptive registry implementation. With the current stack, `near_miss` is never returned.
- `GovernanceActMatch.Unmatched` → outcome `"new_template"` (no match — `namespace` is inferred from `messageType` via `GovernanceActMatchingService.resolveNamespaces()`, sorted alphabetically, selecting the first; `templateName` is derived from content keywords). If `resolveNamespaces()` returns empty (no catalogue entries for the message type), `namespace` defaults to `"governance:uncategorised"`.

### Generation

| Tool | Type | Signature |
|------|------|-----------|
| `generate_variations` | `@PlatformMutation` | `(String namespace, String templateName, Optional<Integer> count)` → `List<String>` |

Calls `VariationSeeder.seed(templateDefinition, language)`. Checks `Instance<VariationSeeder>.isResolvable()` — returns `UnsupportedOperationException` (501 via `@WrapBusinessError`) when `corpus-llm/` is not on classpath. `count` defaults to 10. The `VariationSeeder` SPI has no `count` parameter — `LlmVariationSeeder` embeds the requested count in the LLM prompt. The tool truncates the result to `count` as a safety net: `result.subList(0, Math.min(count, result.size()))`.

### Validation

| Tool | Type | Signature |
|------|------|-----------|
| `validate_candidates` | `@PlatformQuery` | `(String namespace)` → `ValidationReport` |

`ValidationReport` record: `(String namespace, List<CandidateValidation> candidates, int passCount, int failCount, List<CollisionDetail> collisions)`. `CandidateValidation`: `(UUID candidateId, String pattern, boolean passed, String failureReason)`. Runs `CollisionDetector.detect()` for cross-namespace collision check. For quality verification: builds a **temporary `InMemoryTemplateRegistry`** with existing namespace patterns + all STAGED candidate patterns merged, then runs `CorpusQualityHarness.evaluate()` against it — this simulates the post-approval state so candidate fixtures can match. Quality threshold from `casehub.qhorus.corpus-expansion.quality-threshold` (default 0.8).

### Staging

| Tool | Type | Signature |
|------|------|-----------|
| `stage_candidate` | `@PlatformMutation` | `(String namespace, String templateName, String pattern, String candidateType, Optional<String> variables, Optional<String> applicableTypes, Optional<Long> sourceMessageId)` → `CorpusCandidate` |
| `list_candidates` | `@PlatformQuery` | `(Optional<String> status, Optional<String> namespace, Optional<String> templateName)` → `List<CorpusCandidate>` |

`candidateType` validated as `CandidateType` enum. `variables` is a JSON string of variable definitions (same format as corpus YAML `variables` block — see §4 for JSON schema). `applicableTypes` is a comma-separated list of `MessageType` names (e.g. `"COMMAND,DONE"`); empty or absent means all types. `createdBy` resolved from `CurrentPrincipal.actorId()`.

### Approval

| Tool | Type | Signature |
|------|------|-----------|
| `approve_candidate` | `@PlatformMutation` | `(UUID candidateId, Optional<String> rationale)` → `CorpusCandidate` |
| `approve_validated` | `@PlatformMutation` | `(String namespace)` → `ApprovalResult` |
| `reject_candidate` | `@PlatformMutation` | `(UUID candidateId, String reason)` → `CorpusCandidate` |
| `deactivate_candidate` | `@PlatformMutation` | `(UUID candidateId)` → `CorpusCandidate` |

`ApprovalResult` record: `(int approvedCount, int skippedCount, List<UUID> approvedIds, List<CandidateValidation> failures)`. Batch tool approves all STAGED candidates for a namespace that pass validation — failures are reported but don't block other candidates.

### Analysis

| Tool | Type | Signature |
|------|------|-----------|
| `corpus_quality_report` | `@PlatformQuery` | `(String namespace)` → `CorpusQualityReport` |

Returns the platform `CorpusQualityReport` record.

**Fixture construction:** The tool builds `List<VariationFixture>` from two sources, combined:

1. **Registry patterns** — for each template in the namespace (`registry.schemas(namespace)`), each pattern is converted to a positive fixture by substituting test values into `${variable}` placeholders (same logic as `CollisionDetector.substituteTestValues()`): enum constraints use the first enum value, string constraints use `"__test_{varName}__"`. Each fixture has `expectMatch=true`, `templateName` = the owning template.
2. **STAGED candidates** — STAGED candidates for the namespace (`candidateStore.findByNamespaceAndStatus(namespace, STAGED)`) are converted to fixtures the same way. These verify that candidates would match correctly if approved.

**Temporary registry:** `CorpusQualityHarness.evaluate()` calls `registry.match()` internally, so candidate patterns must be registered for STAGED fixtures to match. The tool builds a **temporary `InMemoryTemplateRegistry`** with existing patterns + STAGED candidate patterns merged, constructs a `CorpusQualityHarness` against it, and runs `evaluate()`. The temporary registry simulates post-approval state; it is discarded after evaluation.

This gives `CorpusQualityHarness` a comprehensive test suite for the namespace without requiring manually-written `*.variations.yaml` files.

## 6. Approval and Hot-Load

### Approval Flow (D5, D3)

On `approve_candidate(candidateId, rationale)`:

1. **Gate check (D3):**
   - `PATTERN`: validation must pass (collision-free, quality threshold met)
   - `TEMPLATE`: validation + the tool call itself is the explicit confirmation
   - `NAMESPACE`: validation + `rationale` parameter required (throws `IllegalArgumentException` if absent)
2. **Validate:** Run `CorpusCandidateValidator.validate(candidate, registry)`:
   - **Weak-pattern check:** `PatternDiscriminator.hasLiteralAnchor(candidate.pattern())` must return `true`. A pattern with no literal word anchor (e.g. `"${task} ${assignee}"`) matches almost any input and provides zero discriminating power. This is the same filter that `GovernanceCorpusBootstrap.loadCorpus()` applies to YAML corpus patterns — candidate patterns must meet the same standard. Reject with a clear error message: `"Pattern has no literal anchor — after removing ${variable} references, at least one alphabetic word of 2+ characters is required."`
   - Deserialize `candidate.variables()` JSON to `Map<String, VariableConstraint>` (see §4 for JSON schema and parsing convention)
   - `CollisionDetector.detect(List.of(candidate.pattern()), parsedVariables, namespace, templateName, registry)` → must return empty
   - Build a **temporary `InMemoryTemplateRegistry`** with existing patterns merged with the candidate's pattern, construct a `CorpusQualityHarness` against it, build a `VariationFixture` from the candidate (`expectMatch=true`), and evaluate → match rate must meet threshold. The temporary registry is necessary because `CorpusQualityHarness.evaluate()` calls `registry.match()` internally — the candidate pattern must be registered for the fixture to match. The temporary registry is discarded after validation; it does not affect the live registry.
3. **Persist:** Update `CorpusCandidateEntity` → `status = APPROVED`, `reviewedBy = currentPrincipal.actorId()`, `reviewedAt = Instant.now()`.
4. **Hot-load:** Build a merged `TemplateNamespace` from existing patterns (from registry schemas) + the new candidate pattern. Call `InMemoryTemplateRegistry.replaceOrRegister(mergedNamespace)`. For `NAMESPACE` candidates, this creates an entirely new namespace.
5. **Catalogue registration:** Register a `GovernanceActTemplate` in `GovernanceActCatalogue` for the candidate's template, with `applicableTypes` from the candidate. For `PATTERN` candidates where the template already exists in the catalogue, skip (the existing entry already covers it). For `TEMPLATE` and `NAMESPACE` candidates, call `catalogue.register(new GovernanceActTemplate(namespace, templateName, List.of(), candidate.applicableTypes()))`. Without this step, `GovernanceActMatchingService.resolveNamespaces()` would never return the new namespace, making it invisible to the matching pipeline.
6. **Audit:** Dispatch an EVENT message via `MessageDispatcher` to a well-known audit channel (e.g. `system/corpus-expansion`). Sender: `"system:corpus-expansion"`. Telemetry: `{"action": "approved", "candidate_id": "...", "namespace": "...", "template_name": "...", "pattern": "...", "candidate_type": "..."}`.

### Batch Approval

`approve_validated(namespace)`:

1. Query all STAGED candidates for the namespace.
2. Run `CorpusCandidateValidator.validateBatch(candidates, registry)` → per-candidate pass/fail. This initial validation checks each candidate against the original registry.
3. For each passing candidate, **re-validate against the current registry** (`CollisionDetector.detect()` with the live registry, which now includes previously-approved candidates from this batch), then run steps 3–6 from single approval above. If a candidate that passed initial validation now collides with a previously-approved candidate from this batch, it is skipped and reported as a failure. Each candidate's persist+catalogue+hot-load+audit runs in its own `REQUIRES_NEW` transaction boundary — a failure in one candidate's persist does not roll back other candidates. Hot-load (registry mutation) happens AFTER persist succeeds to prevent registry/DB inconsistency.
4. Return `ApprovalResult` with approved IDs and failure details.

### Startup Load (GovernanceCorpusBootstrap augmentation)

After `loadCorpus(registry)` (existing classpath YAML load):

```java
void loadApprovedCandidates(InMemoryTemplateRegistry registry,
                            CorpusCandidateStore candidateStore,
                            GovernanceActCatalogue catalogue) {
    List<CorpusCandidate> approved = candidateStore.findApproved();
    // Group by namespace, merge with existing registry patterns,
    // register catalogue entries, call registry.replaceOrRegister() per namespace
}
```

This runs after `loadCorpus()` so DB-approved patterns supplement (not replace) shipped YAML patterns.

**Merge algorithm** (per namespace):

1. Read existing `TemplateDefinition` entries from the registry via `registry.schemas(namespace)` → current patterns per template.
2. Group DB candidates by `templateName`.
3. For each template: collect DB patterns, deduplicate by **exact string match** against existing YAML patterns (skip duplicates, log at DEBUG). No regex collision detection at startup — candidates were already validated during the approval flow.
4. Build a merged `TemplateNamespace` with all existing templates (preserving their YAML patterns) plus any DB-only patterns appended. For `NAMESPACE` candidates (new namespaces not in the registry), build a fresh `TemplateNamespace` from the candidates alone.
5. Call `registry.replaceOrRegister(mergedNamespace)`.
6. For each candidate's template, register a `GovernanceActTemplate` in the catalogue if not already present (using `catalogue.findByQualifiedName()` to check). This ensures `GovernanceActMatchingService.resolveNamespaces()` returns these namespaces.

`TemplateNamespace` requires at least one template, and each `TemplateDefinition` requires at least one pattern. If all DB patterns for a template are exact duplicates of YAML patterns, the template retains its YAML patterns unchanged — no issue. If a namespace group has only duplicate patterns, the merge produces no net change and `replaceOrRegister()` can be skipped.

### Deactivation (Rollback)

On `deactivate_candidate(candidateId)`:

1. **Persist:** Update `CorpusCandidateEntity` → `status = DEACTIVATED`, `reviewedAt = Instant.now()`.
2. **Cascade removal** — remove the pattern and handle edge cases:
   a. Remove the deactivated pattern from the template's pattern list.
   b. If the template has **zero patterns remaining** (the deactivated pattern was the only one — this happens for TEMPLATE candidates with no YAML patterns):
      - Remove the template from the namespace entirely.
      - Call `catalogue.deregister(namespace + ":" + templateName)` to remove its catalogue entry. (`DefaultGovernanceActCatalogue.deregister()` works for non-built-in entries; built-in entries cannot be deactivated since they have no `CorpusCandidate`.)
   c. If the namespace has **zero templates remaining** (all templates were DB-only — this happens for NAMESPACE candidates):
      - Call `registry.deregister(namespaceName)` instead of `replaceOrRegister()`. (Avoids `TemplateNamespace` constructor throwing `IllegalArgumentException("Namespace must have at least one template")`.)
      - Deregister all remaining catalogue entries for this namespace.
      - Skip step 3.
   d. Otherwise (template still has patterns):
      - Rebuild the namespace and call `registry.replaceOrRegister(rebuiltNamespace)`.
3. **Registry update:** `InMemoryTemplateRegistry.replaceOrRegister(rebuiltNamespace)` (unless step 2c applied).
4. **Audit:** Fire audit EVENT with `"action": "deactivated"`.

### Multi-Node Limitation

`InMemoryTemplateRegistry` is JVM-local. Approved candidates take effect immediately on the approving node. Other cluster nodes converge on restart when `GovernanceCorpusBootstrap` loads approved candidates from the DB. This is the same limitation documented for `PresenceService` (Caffeine cache) and `CompilationCache` (ConcurrentHashMap). (D5)

## 7. LLM-Backed VariationSeeder

### Module: `corpus-llm/`

New optional Maven module. Activated by classpath presence — same pattern as `playbook-bridge/`, `compliance-report/`, `slack-channel/`.

**Dependencies:** `casehub-platform-template-registry-api` (provides `VariationSeeder`, `TemplateDefinition`), `quarkus-langchain4j` (LLM client).

### `LlmVariationSeeder implements VariationSeeder`

```java
@ApplicationScoped
public class LlmVariationSeeder implements VariationSeeder {

    @Inject ChatLanguageModel model;

    @Override
    public List<String> seed(TemplateDefinition template, String language) {
        // Prompt the LLM with existing patterns + variable definitions
        // Ask for N natural-language variations preserving variable slots
        // Parse and return variations
    }
}
```

The seeder receives a `TemplateDefinition` (name, existing patterns, variable constraints) and produces new variations that:
- Preserve `${variable}` slots exactly as named
- Vary the natural language framing (phrasing, sentence structure, tone)
- Maintain the semantic intent of the template
- Respect the `language` parameter (default `"en"`)

The `generate_variations` MCP tool wraps this: it looks up the `TemplateDefinition` from the registry via `UnifiedTemplateRegistry.schema(namespace, templateName)`, converts to a `TemplateDefinition`, and delegates to `VariationSeeder.seed()`.

### Classpath Detection

```java
// In CorpusExpansionMcpService:
@Inject Instance<VariationSeeder> seederInstance;

public List<String> generateVariations(String namespace, String templateName, Optional<Integer> count) {
    if (!seederInstance.isResolvable()) {
        throw new UnsupportedOperationException(
            "generate_variations requires corpus-llm module on classpath");
    }
    // ...
}
```

## 8. Testing Strategy

### CDI-Free Unit Tests (runtime-core)

- `CorpusExpansionServiceTest` — discovery query construction, content deduplication, grouping
- `CorpusCandidateValidatorTest` — collision detection delegation, quality threshold enforcement via temporary registry, edge cases (empty namespace, single pattern)
- `CorpusApprovalServiceTest` — approval flow (validate → persist → hot-load → catalogue → audit), differentiated gates (PATTERN vs TEMPLATE vs NAMESPACE), deactivation cascade (last-pattern removes template, last-template deregisters namespace, catalogue cleanup), batch approval (partial failures, per-candidate transactions, inter-candidate collision detection via re-validation)
- `GovernanceActDetectorTest` — new test for sentinel marker: verify `Unmatched` case produces advisory with `template_namespace = "governance:unmatched"` in evidence

CDI-free tests construct POJOs directly with mock/stub dependencies: `InMemoryCorpusCandidateStore`, `InMemoryTemplateRegistry`, mock `GovernanceActCatalogue`. `CorpusApprovalService` needs `tracingConfig` set to disabled-tracing (same pattern as MessageService CDI-free tests).

### Store Contract Tests (persistence-memory)

- `CorpusCandidateStoreContractTest` (abstract base) — CRUD, findByStatus, findByNamespace, findByNamespaceAndStatus, findApproved
- `InMemoryCorpusCandidateStoreTest` — concrete runner

### Integration Tests (runtime)

- `CorpusExpansionIntegrationTest` (`@QuarkusTest @TestTransaction`) — full MCP tool surface: stage → list → validate → approve → verify hot-loaded via `matchGovernanceAct`. Uses `InMemoryCorpusCandidateStore` via `persistence-memory` test dep.
- `GovernanceCorpusBootstrapTest` — verify startup loads approved candidates from DB after classpath YAML, verify DEBUG logging on duplicate patterns (exact string dedup per settled R1-09)
- `SentinelMarkerIntegrationTest` — dispatch a message with no matching template, verify ledger entry has `template_namespace = "governance:unmatched"`

Integration tests follow existing patterns:
- `QuarkusTransaction.requiringNew()` for dispatch-dependent assertions (observer dispatch deferred to `afterCompletion`)
- `@TestTransaction` for direct store assertions
- Unique channel names per test (RateLimiter is `@ApplicationScoped`, state doesn't roll back)

### LLM Tests (corpus-llm)

- `LlmVariationSeederTest` (`@QuarkusTest`, profile-gated behind `-Pwith-llm`) — verify seeder produces valid variations preserving variable slots
- CDI-free unit test with mock `ChatLanguageModel` for prompt structure verification

## 9. Migration

**V63:** `corpus_candidate` table (see DDL in Section 4). Lives in `runtime/src/main/resources/db/qhorus/migration/V63__corpus_candidate.sql`.

No ledger migration needed — the sentinel marker uses existing `template_namespace` and `template_name` columns.

## 10. Configuration

| Key | Default | Description |
|-----|---------|-------------|
| `casehub.qhorus.corpus-expansion.enabled` | `true` | Gates all corpus expansion MCP tools |
| `casehub.qhorus.corpus-expansion.quality-threshold` | `0.8` | CorpusQualityHarness pass threshold for candidate approval |

Registered in `QhorusConfig` as a nested `CorpusExpansion` interface:

```java
interface CorpusExpansion {
    @WithDefault("true")
    boolean enabled();

    @WithDefault("0.8")
    double qualityThreshold();
}
```

## References

- `runtime-core/.../GovernanceActDetector.java` — dispatch-time detection; sentinel marker target (§3)
- `runtime/.../GovernanceCorpusBootstrap.java` — startup corpus loading; augmentation target (§6)
- `runtime-core/.../GovernanceActMatchingService.java` — matching service wrapping UnifiedTemplateRegistry
- `runtime/.../LedgerWriteService.java:478-510` — `populateTemplateMatch()` advisory scanning (§3)
- `platform/template-registry-api/.../CollisionDetector.java` — collision validation (§6)
- `platform/template-registry-api/.../CorpusQualityHarness.java` — quality evaluation (§6)
- `platform/template-registry-api/.../CorpusQualityReport.java` — quality report record
- `platform/template-registry-api/.../VariationSeeder.java` — SPI for pattern generation (§7)
- `platform/template-registry-api/.../VariationFixtureLoader.java` — fixture loading for quality evaluation (§5)
- `api/governance/GovernanceMatchReader.java` — reader interface for unmatched message discovery (§3, §5)
- `platform/template-registry-api/.../CorpusLoader.java` — YAML corpus parsing
- `graphql/.../GovernanceService.java` — existing governance MCP tools (separate `@McpDomain`)
- `playbook-bridge/` — optional module pattern reference (§7)
- `api/src/main/resources/corpus/governance/*.corpus.yaml` — 5 shipped corpus files (11 templates)
- Issue #547 — governance act matching infrastructure (WARN logging)
- Issue #550 — configurable governance extraction policy (extraction layers)
- Issue #553 — NLP_DETECT baseline (LLM verification SPI)

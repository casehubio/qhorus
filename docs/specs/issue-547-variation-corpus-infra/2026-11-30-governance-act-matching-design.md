# Governance Act Matching Infrastructure

**Issue:** casehubio/qhorus#547
**Date:** 2026-11-30
**Branch:** issue-547-variation-corpus-infra

## Summary

Wire the platform's template matching engine (`casehub-platform-template-registry-api`) into qhorus so that governance act templates are deterministically matched against agent prose at dispatch time. The corpus YAML files and template catalogue already exist (#552, #548, #551). This issue builds the runtime service that loads the corpus, matches messages, and records results in the normative ledger.

## Design Principle

Agents communicate in prose. The governance system extracts structured acts from that prose. The variation corpus makes extraction reliable without requiring LLM inference on every message. Deterministic regex matching against a curated corpus is the primary path; LLM fallback is a separate follow-up.

## Architecture

### Component Overview

```
corpus/governance/*.corpus.yaml  (api/ resources, committed source)
         │
         ▼
GovernanceCorpusBootstrap         (runtime/governance/, @StartupEvent)
         │  loads via CorpusLoader
         ▼
InMemoryTemplateRegistry          (platform template-registry-api)
         │  registered as @ApplicationScoped
         ▼
GovernanceActMatchingService      (runtime-core/governance/, POJO)
         │  match(content, messageType) → GovernanceActMatch
         ▼
GovernanceActMatchingObserver     (runtime/governance/, MessageObserver LOCAL)
         │  post-dispatch: observes messages, calls service, records result
         ▼
MessageLedgerEntryRepository      (runtime/ledger/)
         │  updateTemplateMatch(messageId, namespace, name, fields, score)
         ▼
MessageLedgerEntry                (existing columns: template_namespace/name/fields/score)
```

### New Classes

#### 1. `GovernanceActMatch` (api/governance/)

Result record for a governance act match attempt:

```java
public sealed interface GovernanceActMatch {
    record Matched(String namespace, String templateName,
                   Map<String, String> fields, double score) implements GovernanceActMatch {}
    record NearMiss(String namespace, String suggestedTemplate,
                    String suggestedFormat) implements GovernanceActMatch {}
    record Unmatched() implements GovernanceActMatch {}
}
```

Mirrors `TemplateMatch` from the platform but without the `patternIndex` and `version` internals — a qhorus-scoped result type.

#### 2. `GovernanceActMatchingService` (runtime-core/governance/, POJO)

Constructor-injected with `UnifiedTemplateRegistry` and `GovernanceActCatalogue`. Core method:

```java
public GovernanceActMatch match(String content, MessageType messageType)
```

Logic:
1. Query `GovernanceActCatalogue.findByApplicableType(messageType)` to get candidate templates
2. For each candidate, derive the namespace from `template.namespace()`
3. Call `registry.match(namespace, content)` — the platform's regex engine
4. Return the best `Matched`, or `NearMiss`, or `Unmatched`

The type filter narrows the search space: a COMMAND message only checks templates whose `applicableTypes` includes COMMAND (assignment, escalation). A DONE message only checks completion_report. This prevents false positives and reduces work.

Templates with empty `applicableTypes` (implicit_commitment, implicit_agreement) match against ALL message types — they represent cross-cutting governance acts.

#### 3. `CdiGovernanceActMatchingService` (runtime/cdi/)

CDI wrapper — `@ApplicationScoped`, `@Inject` constructor. Same pattern as `CdiCausalGraphService`.

#### 4. `GovernanceCorpusBootstrap` (runtime/governance/)

`@ApplicationScoped`, `@Observes StartupEvent`:
1. Load corpus YAML files via `CorpusLoader` from classpath resources (`corpus/governance/`)
2. Register each `TemplateNamespace` into the `InMemoryTemplateRegistry`
3. Per-namespace try-catch (same error isolation pattern as `ChannelConfigBootstrap`)

The `InMemoryTemplateRegistry` is produced as an `@ApplicationScoped` CDI bean — the bootstrap populates it at startup.

#### 5. `GovernanceActMatchingObserver` (runtime/governance/)

`MessageObserver` with scope `LOCAL`:

```java
public void onMessage(MessageReceivedEvent event) {
    if (event.messageType() == null || event.content() == null) return;

    MessageType type = MessageType.valueOf(event.messageType());
    GovernanceActMatch result = matchingService.match(event.content(), type);

    switch (result) {
        case GovernanceActMatch.Matched m -> recordMatch(event.messageId(), m);
        case GovernanceActMatch.NearMiss n -> logNearMiss(event, n);
        case GovernanceActMatch.Unmatched u -> logUnmatched(event, type);
    }
}
```

**Match recording:** Calls `MessageLedgerEntryRepository.updateTemplateMatch()` to set the template columns on the existing ledger entry. Uses the `messageId` from the event to look up the entry.

**NearMiss logging:** WARN log with the event's channel, type, and the suggested template/format — a targeted signal that a specific pattern is close to matching.

**Unmatched logging:** WARN log when the message type maps to at least one template in the catalogue (meaning we expected to match something but didn't). Messages with types that have no applicable templates are silently skipped — no log noise for STATUS messages when no STATUS template exists.

**EVENT exclusion:** `event.content()` is null for EVENTs (enforced by `MessageDispatch.Builder.build()`), so they're filtered by the null check.

#### 6. `MessageLedgerEntryRepository.updateTemplateMatch()` (runtime/ledger/)

New method on the existing repository:

```java
void updateTemplateMatch(Long messageId, String namespace, String name,
                         String fields, Double score);
```

Targeted UPDATE on the joined subclass table — sets the four template columns by message ID. No-op if the entry doesn't exist (e.g. LAST_WRITE overwrites that skip the ledger write). The fields parameter is pre-serialised JSON from `ObjectMapper`.

### Configuration

```yaml
casehub:
  qhorus:
    governance:
      matching:
        enabled: true          # master switch (default true)
        log-unmatched: true    # WARN log for unmatched (default true)
```

Both are runtime config — no build-time gate needed since the corpus is always on the classpath. When disabled, the observer returns immediately (no matching, no logging).

### Dependencies

No new Maven dependencies. `casehub-platform-template-registry-api` is already a dependency of `api/pom.xml` (used by `GovernanceCorpusValidationTest`). The runtime modules need a dependency on it for `InMemoryTemplateRegistry`, `CorpusLoader`, and `TemplateMatch`.

### Testing Strategy

**CDI-free unit tests:**
- `GovernanceActMatchingServiceTest` — construct with `InMemoryTemplateRegistry` + `DefaultGovernanceActCatalogue`, test matching across all 11 templates, type filtering, NearMiss detection, Unmatched for non-matching content
- `GovernanceCorpusBootstrapTest` — verify classpath loading produces expected namespaces and template counts

**Integration tests (`@QuarkusTest`):**
- `GovernanceActMatchingObserverTest` — dispatch messages, verify ledger entries get template match columns populated
- Use `QuarkusTransaction.requiringNew()` for dispatches (observer fires post-commit via `afterCompletion`)

### What This Issue Does NOT Include

- LLM adaptive fallback (`AdaptiveTemplateRegistry`) — requires langchain4j + embedding model, separate issue
- `VariationStore` persistence for learned variations — platform #1010
- Standalone YAML corpus loader CDI bean — platform #1011
- Corpus content expansion (more patterns) — follow-up after matching proves which gaps exist
- MCP tools for governance act queries — follow-up

## References

- `api/src/main/resources/corpus/governance/*.corpus.yaml` — existing corpus files (#552)
- `api/src/main/java/io/casehub/qhorus/api/governance/` — GovernanceActTemplate, GovernanceActCatalogue, BuiltInGovernanceActs (#548, #551)
- `platform/template-registry-api/` — CorpusLoader, InMemoryTemplateRegistry, RegexTemplateCompiler, TemplateMatch, UnifiedTemplateRegistry
- `platform/template-registry-llm/` — AdaptiveTemplateRegistry (future LLM fallback)
- `runtime/ledger/LedgerWriteService.java:478` — existing populateTemplateMatch() for advisory evidence path (#546)
- `runtime-core/ledger/MessageLedgerEntry.java:117-127` — existing template match columns (V2010)
- `runtime-core/ledger/CausalGraphService.java` — POJO pattern reference
- `runtime/cdi/CdiCausalGraphService.java` — CDI wrapper pattern reference
- `runtime/channel/ChannelConfigBootstrap.java` — StartupEvent bootstrap pattern

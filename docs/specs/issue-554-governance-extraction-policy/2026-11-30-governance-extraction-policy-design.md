# Governance Extraction Channel Policy — Baseline + MCP_STRUCTURED

**Issue:** casehubio/qhorus#554
**Date:** 2026-11-30
**Status:** Design

## Summary

Add per-channel composable governance extraction layers. NLP_DETECT (#553) is the always-on baseline — it runs against every dispatched message regardless of channel configuration. `MCP_STRUCTURED` is the first composable layer: agents declare governance acts explicitly via `send_message` parameters with deterministic score 1.0. When both paths produce results for the same message, the system compares template names and flags mismatches as WARNING advisories — delivering NLP_AUDIT-like behaviour without a separate layer.

## Architecture

### Layer model

Two layers ship in this issue. NLP_DETECT is not configurable — it always runs. MCP_STRUCTURED is opt-in per channel.

| Layer | Source tag | Score | Configurable | Description |
|-------|-----------|-------|-------------|-------------|
| NLP_DETECT | `governance:detect` | NLP confidence | No (always on) | Watches prose for governance acts via GovernanceActMatchingService |
| MCP_STRUCTURED | `governance:structured` | 1.0 | Per-channel | Agents declare template + fields explicitly at MCP boundary |
| Mismatch | `governance:mismatch` | N/A | Automatic | WARNING when NLP and structured disagree on template name |

Future layers (NLP_AUDIT, CORPUS_MATCH) add to this model without changing the architecture.

### Channel configuration

Governance layers are configured via the existing `Channel.policyOverrides` mechanism — no new database field or migration.

**Key:** `governance-layers`
**Value:** Comma-separated layer names (e.g. `MCP_STRUCTURED`)

```yaml
casehub.qhorus.channels:
  coordination:
    policy-overrides:
      governance-layers: MCP_STRUCTURED
  slack-support:
    policy-overrides: {}                            # baseline only (NLP_DETECT always on)
  compliance-review:
    policy-overrides:
      governance-layers: MCP_STRUCTURED             # gets mismatch detection from baseline comparison
```

Runtime API: `ChannelService.setPolicyOverrides(channelId, Map.of("governance-layers", "MCP_STRUCTURED"))`.

### Dispatch pipeline flow

```
MCP boundary (QhorusTestHelper.sendMessage)
  │
  ├─ template + template_fields provided?
  │   YES → validate template against GovernanceActCatalogue
  │        → build StructuredDeclaration record
  │        → set on StructuredDeclarationHolder (@RequestScoped)
  │   NO  → holder stays empty
  │
  ▼
MessageService.dispatch()
  │
  ├─ Read StructuredDeclarationHolder (guarded — may be inactive)
  ├─ Read Channel.policyOverrides → parse governance-layers
  │
  ▼
GovernanceActDetector.detect(content, type, sender, channelId,
                              structuredDeclaration, enabledLayers)
  │
  ├─ NLP_DETECT: always runs (unchanged from #553)
  │   → produces advisory with source "governance:detect"
  │
  ├─ MCP_STRUCTURED: only when structured != null AND MCP_STRUCTURED in enabledLayers
  │   → produces advisory with source "governance:structured", score 1.0
  │
  ├─ Mismatch comparison: when both NLP and structured produced results
  │   → same template name: no mismatch
  │   → different template name: WARNING advisory, source "governance:mismatch"
  │
  ▼
Advisories merge into dispatch advisory list
  │
  ▼
LedgerWriteService.populateTemplateMatch()
  → takes first advisory with template_name evidence
  → structured advisory (score 1.0) placed first → wins for ledger storage
```

## Components

### 1. GovernanceExtractionLayer enum

**Location:** `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java`

```java
public enum GovernanceExtractionLayer {
    MCP_STRUCTURED;

    public static Set<GovernanceExtractionLayer> fromCsv(String csv) {
        // parse CSV, ignore unknown values with WARN log, return EnumSet
    }

    public static String toCsv(Set<GovernanceExtractionLayer> layers) {
        // sorted, comma-separated
    }
}
```

Unknown values in the CSV are logged at WARN and skipped — forward compatibility for layers not yet in this version.

### 2. GovernanceLayerResolver

**Location:** `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceLayerResolver.java`

Static utility that reads governance layers from a Channel's policyOverrides:

```java
public final class GovernanceLayerResolver {
    private static final String KEY = "governance-layers";

    public static Set<GovernanceExtractionLayer> resolve(Channel channel) {
        if (channel == null || channel.policyOverrides() == null) return Set.of();
        String csv = channel.policyOverrides().get(KEY);
        if (csv == null || csv.isBlank()) return Set.of();
        return GovernanceExtractionLayer.fromCsv(csv);
    }
}
```

### 3. StructuredDeclaration record

**Location:** `api/src/main/java/io/casehub/qhorus/api/governance/StructuredDeclaration.java`

```java
public record StructuredDeclaration(
    String namespace,
    String templateName,
    Map<String, String> fields
) {
    public StructuredDeclaration {
        if (templateName == null || templateName.isBlank())
            throw new IllegalArgumentException("templateName is required");
        fields = fields != null ? Map.copyOf(fields) : Map.of();
    }
}
```

Namespace is nullable — when omitted, the system does not constrain which namespace to match against. When present, mismatch detection compares namespace + name.

### 4. StructuredDeclarationHolder

**Location:** `runtime/src/main/java/io/casehub/qhorus/runtime/governance/StructuredDeclarationHolder.java`

```java
@RequestScoped
public class StructuredDeclarationHolder {
    private StructuredDeclaration declaration;

    public void set(StructuredDeclaration declaration) { this.declaration = declaration; }
    public StructuredDeclaration get() { return declaration; }
    public void clear() { this.declaration = null; }
}
```

Follows the `InboundTenancyContext` pattern — `@RequestScoped`, auto-cleared per request. CDI-free tests construct the POJO directly (public no-arg constructor).

### 5. GovernanceActDetector changes

**Location:** `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`

New overload alongside the existing `detect(content, type, sender, channelId)`:

```java
public List<DispatchAdvisory> detect(String content, MessageType type,
                                      String sender, UUID channelId,
                                      StructuredDeclaration structured,
                                      Set<GovernanceExtractionLayer> enabledLayers) {
    // 1. NLP_DETECT: always runs (call existing logic)
    // 2. MCP_STRUCTURED: when structured != null AND MCP_STRUCTURED in enabledLayers
    //    → build advisory with source "governance:structured", score 1.0
    // 3. Compare: when both produced a template match
    //    → different template name → WARNING mismatch advisory
    // 4. Order: structured advisory first (wins for ledger population)
}
```

The existing 4-arg `detect()` delegates to the new overload with `null` structured and empty layers — backward compatible.

**Mismatch logic:**
- NLP matched template `A`, structured declares template `B` → `governance:mismatch` WARNING
- NLP matched `A`, structured declares `A` → both advisories, no mismatch
- NLP unmatched, structured declares `A` → structured advisory only
- NLP matched `A`, no structured → NLP advisory only (baseline behaviour)
- When namespace is specified on the structured declaration, comparison includes namespace

### 6. MessageService.dispatch() changes

Minimal change to the existing governance detection block (line 613-625):

```java
// Before calling detect():
StructuredDeclaration structured = null;
Set<GovernanceExtractionLayer> enabledLayers = Set.of();
if (structuredDeclarationHolder.isResolvable()) {
    try {
        structured = structuredDeclarationHolder.get().get();
    } catch (ContextNotActiveException e) {
        // background context — no structured declaration
    }
}
if (ch != null) {
    enabledLayers = GovernanceLayerResolver.resolve(ch);
}

// Call the extended detect():
var govAdvisories = governanceActDetector.detect(
        dispatch.content(), dispatch.type(), dispatch.sender(),
        dispatch.channelId(), structured, enabledLayers);
```

The `Instance<StructuredDeclarationHolder>` is injected via constructor on `CdiMessageService`. CDI-free tests pass `null` for the holder instance (no structured declarations in pure unit tests).

### 7. QhorusTestHelper.sendMessage() changes

Add two new optional params to the full-param overload:

```java
public DispatchResult sendMessage(String channelName, String sender,
                                  String type, String content,
                                  String payload, String correlationId,
                                  Long inReplyTo, List<String> artefactRefs,
                                  String target, String deadline,
                                  String subjectId, String causedByEntryId,
                                  String topic,
                                  String template, String templateFields) {
    // existing logic...

    // NEW: structured declaration handling
    if (template != null && !template.isBlank()) {
        // validate: template must exist in GovernanceActCatalogue
        // parse templateFields as JSON → Map<String, String>
        // build StructuredDeclaration
        // set on StructuredDeclarationHolder
    }

    // dispatch as normal
    DispatchResult dispatchResult = messageDispatcher.dispatch(builder.build());
    // ...
}
```

Existing overloads pass `null, null` for the new params — zero breakage.

Template validation: `GovernanceActCatalogue.findByQualifiedName(template)` — if not found, throw `IllegalArgumentException`. The qualified name format is `namespace:templateName` (e.g. `governance:task:assignment`).

### 8. MCP tools

Add to `GovernanceApi`:

```java
@PlatformMutation("Set governance extraction layers for a channel")
GovernanceLayersResult setGovernanceLayers(UUID channelId, String layers);

@PlatformQuery("Get governance extraction layers for a channel")
GovernanceLayersResult getGovernanceLayers(UUID channelId);
```

Implementation delegates to `ChannelService.setPolicyOverrides()` with key `governance-layers`.

`GovernanceLayersResult` record: `(Set<GovernanceExtractionLayer> layers, String raw)`.

## Testing

### CDI-free unit tests (runtime-core)

**GovernanceActDetectorTest** — new tests:
- `structured_producesAdvisoryWithScore1` — structured declaration → advisory with source `governance:structured`, score 1.0
- `structured_ignoredWhenLayerNotEnabled` — structured provided but MCP_STRUCTURED not in enabledLayers → no structured advisory
- `mismatch_warningWhenTemplatesDiffer` — NLP detects `assignment`, structured declares `approval` → WARNING advisory
- `noMismatch_whenTemplatesMatch` — both detect `assignment` → two advisories, no mismatch
- `structured_standsAlone_whenNlpUnmatched` — NLP finds nothing, structured declares → structured advisory only
- `nlp_standsAlone_whenNoStructured` — no structured declaration → baseline behaviour unchanged

**GovernanceLayerResolverTest** — new test class:
- `resolve_emptyWhenNoPolicyOverrides`
- `resolve_parsesCSV`
- `resolve_ignoresUnknownLayers`
- `resolve_emptyWhenKeyAbsent`

**GovernanceExtractionLayerTest** — new test class:
- `fromCsv_singleLayer`
- `fromCsv_multipleLayers`
- `fromCsv_unknownSkippedWithWarning`
- `toCsv_sortedOutput`

### Integration tests (runtime)

**GovernanceActDetectorIntegrationTest** — new tests:
- `sendMessage_withTemplate_populatesLedgerEntry` — `sendMessage` with template/templateFields on a channel with MCP_STRUCTURED → ledger entry has template match with score 1.0
- `sendMessage_withTemplate_mismatchDetected` — template declares `approval` but content is `assigning task to agent` → mismatch advisory in dispatch result
- `sendMessage_withTemplate_channelWithoutLayer_ignoresStructured` — channel has no governance-layers → structured params ignored, only NLP runs

## Scope boundaries

**In scope:**
- `GovernanceExtractionLayer` enum with MCP_STRUCTURED
- `policyOverrides`-based channel configuration
- `StructuredDeclaration` record and `StructuredDeclarationHolder`
- Extended `GovernanceActDetector.detect()` with structured + layer params
- `QhorusTestHelper.sendMessage()` gains template/templateFields params
- MCP tools: `setGovernanceLayers`, `getGovernanceLayers`
- Mismatch comparison when both paths fire

**Out of scope:**
- NLP_AUDIT as a separate layer (mismatch comparison already delivers this)
- CORPUS_MATCH layer (future issue)
- REST/A2A/connector-layer structured declarations (can be added incrementally per D2)
- DB migration (using policyOverrides per D1)

## References

- [Issue #554](https://github.com/casehubio/qhorus/issues/554) — this issue
- [Issue #550](https://github.com/casehubio/qhorus/issues/550) — full composable policy design
- [Issue #553](https://github.com/casehubio/qhorus/issues/553) — NLP_DETECT baseline (landed)
- `runtime-core/.../governance/GovernanceActDetector.java` — NLP detection POJO
- `runtime/.../cdi/CdiMessageService.java:88-89` — detector wiring
- `runtime-core/.../message/MessageService.java:613-625` — governance detection call site
- `api/.../channel/Channel.java:39` — policyOverrides field
- `runtime-core/.../channel/ChannelService.java:271` — setPolicyOverrides merge semantics
- `runtime/.../ledger/LedgerWriteService.java:478-510` — populateTemplateMatch from advisories
- `runtime/.../identity/InboundTenancyContext.java` — @RequestScoped holder pattern
- `testing/.../QhorusTestHelper.java:494-606` — sendMessage MCP tool boundary

# Configurable Governance Extraction Policy — CORPUS_MATCH + YAML Config

**Issue:** casehubio/qhorus#550
**Date:** 2026-11-30
**Status:** Design
**Builds on:** #554 (baseline + MCP_STRUCTURED, landed)

## Summary

Extend the governance extraction layer framework (#554) with two new enum values (`CORPUS_MATCH`, `NLP_AUDIT`), wire CORPUS_MATCH behavior into `GovernanceActDetector`, and add a first-class `governanceLayers` YAML property to `ChannelConfig`. NLP_AUDIT is a declared-but-deferred enum value — its behavior requires an LLM verification SPI that does not yet exist.

## Architecture

### Layer model (complete after this issue)

| Layer | Source tag | Score | Configurable | Status |
|-------|-----------|-------|-------------|--------|
| NLP_DETECT | `governance:detect` | NLP confidence | No (always on) | Landed (#553) |
| MCP_STRUCTURED | `governance:structured` | 1.0 | Per-channel | Landed (#554) |
| CORPUS_MATCH | `governance:corpus` | 1.0 | Per-channel | **This issue** |
| NLP_AUDIT | — | — | Per-channel | Enum only (behavior deferred) |
| Mismatch | `governance:mismatch` | N/A | Automatic | Landed (#554) |

### CORPUS_MATCH behavior: tag upgrade

CORPUS_MATCH uses the same `GovernanceActMatchingService.match()` call that NLP_DETECT uses — the matching engine (`UnifiedTemplateRegistry`) is deterministic regex/structural matching, not LLM inference. The difference is confidence interpretation: when CORPUS_MATCH is enabled, matched results are tagged as deterministic (`governance:corpus`, score 1.0) instead of NLP-inferred (`governance:detect`, natural score).

No double-matching. When NLP_DETECT eventually gets LLM capabilities, the tag-upgrade branch naturally splits into two separate matching calls without changing the advisory contract.

### Dispatch pipeline flow (updated)

```
GovernanceActDetector.detect(content, type, sender, channelId,
                              structuredDeclaration, enabledLayers)
  │
  ├─ MCP_STRUCTURED: when structured != null AND MCP_STRUCTURED in enabledLayers
  │   → advisory with source "governance:structured", score 1.0
  │
  ├─ Content matching: matchingService.match(content, type)
  │   ├─ Matched + CORPUS_MATCH in enabledLayers:
  │   │   → advisory with source "governance:corpus", score 1.0
  │   ├─ Matched + CORPUS_MATCH NOT in enabledLayers:
  │   │   → advisory with source "governance:detect", natural score (baseline)
  │   ├─ NearMiss:
  │   │   → advisory with source "governance:detect" (unchanged)
  │   └─ Unmatched: no advisory
  │
  ├─ Gap check: implicit namespace → check commitment records (unchanged)
  │
  ├─ Mismatch check: when both structured and content match produced results
  │   → different template → WARNING advisory (unchanged)
  │
  ▼
Advisories merge into dispatch advisory list
```

### Channel YAML configuration

After this issue, channels can declare governance layers two ways:

**First-class property (new):**
```yaml
casehub.qhorus.channels:
  coordination:
    governance-layers:
      - MCP_STRUCTURED
      - CORPUS_MATCH
  slack-support: {}                                    # baseline only
  compliance-review:
    governance-layers:
      - MCP_STRUCTURED
      - CORPUS_MATCH
```

**policyOverrides (existing, unchanged):**
```yaml
casehub.qhorus.channels:
  coordination:
    policy-overrides:
      governance-layers: MCP_STRUCTURED,CORPUS_MATCH
```

Both paths produce the same result. The first-class property takes precedence when both are set.

## Components

### 1. GovernanceExtractionLayer enum changes

**Location:** `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java`

Add two values:
```java
public enum GovernanceExtractionLayer {
    MCP_STRUCTURED,
    NLP_AUDIT,
    CORPUS_MATCH;
}
```

`NLP_AUDIT` is a recognized enum value — channels can declare it, `fromCsv` parses it, `toCsv` serializes it. The detector does not act on it yet. This is intentional: when the LLM verification SPI lands, the enum value is already deployed and channels already configured.

### 2. GovernanceActDetector changes

**Location:** `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`

Add constant:
```java
private static final String CORPUS_SOURCE = "governance:corpus";
```

Modify the content matching block in `detect()`. Where the NLP match produces `matchedAdvisory(m)`, check if CORPUS_MATCH is enabled:

```java
case GovernanceActMatch.Matched m -> {
    if (enabledLayers.contains(GovernanceExtractionLayer.CORPUS_MATCH)) {
        advisories.add(corpusAdvisory(m));
    } else {
        advisories.add(matchedAdvisory(m));
    }
    // gap check and mismatch check remain unchanged
}
```

New helper:
```java
private DispatchAdvisory corpusAdvisory(GovernanceActMatch.Matched m) {
    Map<String, Object> evidence = new LinkedHashMap<>();
    evidence.put("template_namespace", m.namespace());
    evidence.put("template_name", m.templateName());
    try {
        evidence.put("template_fields", objectMapper.writeValueAsString(m.fields()));
    } catch (JsonProcessingException e) {
        evidence.put("template_fields", m.fields().toString());
    }
    evidence.put("template_score", 1.0);
    return new DispatchAdvisory(CORPUS_SOURCE, Severity.ADVISORY,
            "Corpus-matched governance act: " + m.namespace() + ":" + m.templateName(),
            evidence, SuggestedAction.LOG);
}
```

The difference from `matchedAdvisory()`: source is `governance:corpus`, score is hardcoded to 1.0 (deterministic), message prefix is "Corpus-matched".

### 3. ChannelConfig.governanceLayers

**Location:** `runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java`

Add to `ChannelConfig`:
```java
Optional<List<GovernanceExtractionLayer>> governanceLayers();
```

### 4. ChannelConfigBootstrap changes

**Location:** `runtime/src/main/java/io/casehub/qhorus/runtime/channel/ChannelConfigBootstrap.java`

In `toRequest()`, map `governanceLayers` to policyOverrides:
```java
cfg.governanceLayers().ifPresent(layers -> {
    if (!layers.isEmpty()) {
        String csv = GovernanceExtractionLayer.toCsv(EnumSet.copyOf(layers));
        builder.policyOverrides(mergePolicyOverride(
                builder.buildPolicyOverrides(), "governance-layers", csv));
    }
});
```

If both `governanceLayers` and `policyOverrides.governance-layers` are set, the first-class property wins.

In `detectDrift()`, add governance-layers comparison:
```java
cfg.governanceLayers().ifPresent(declared -> {
    Set<GovernanceExtractionLayer> current = GovernanceLayerResolver.resolve(existing);
    Set<GovernanceExtractionLayer> expected = EnumSet.copyOf(declared);
    if (!expected.equals(current)) {
        drifts.add(new ChannelDrift(name, "governanceLayers",
                GovernanceExtractionLayer.toCsv(expected),
                GovernanceExtractionLayer.toCsv(current)));
    }
});
```

### 5. CLAUDE.md documentation

Add a section documenting the governance extraction layer system to CLAUDE.md, covering: enum values, channel configuration, advisory sources, score semantics, and the relationship between layers.

## Testing

### CDI-free unit tests (runtime-core)

**GovernanceExtractionLayerTest** — extend:
- `fromCsv_multipleLayersIncludingCorpusMatch` — parse `MCP_STRUCTURED,CORPUS_MATCH`
- `fromCsv_nlpAuditRecognized` — parse `NLP_AUDIT`
- `toCsv_sortedOutput_allLayers` — verify stable sort order

**GovernanceActDetectorTest** — extend:
- `corpusMatch_upgradesSourceAndScore` — CORPUS_MATCH enabled → `governance:corpus` source, score 1.0
- `corpusMatch_notEnabled_usesDetectSource` — CORPUS_MATCH not enabled → `governance:detect` source, natural score
- `corpusMatch_withStructured_bothPresent` — both MCP_STRUCTURED and CORPUS_MATCH → structured first, corpus second
- `corpusMatch_withStructured_mismatchDetected` — corpus match differs from structured → mismatch WARNING
- `nlpAudit_noEffect` — NLP_AUDIT in enabledLayers does not change behavior

**GovernanceLayerResolverTest** — extend:
- `resolve_multipleLayers` — `MCP_STRUCTURED,CORPUS_MATCH` → both in set

### Integration tests (runtime)

**GovernanceActDetectorIntegrationTest** — extend:
- `dispatchWithCorpusMatch_upgradesScore` — channel with `governance-layers: CORPUS_MATCH`, send matching content → ledger entry with `governance:corpus` source-evidence and score 1.0
- `dispatchWithCorpusMatchAndStructured_bothPresent` — channel with `MCP_STRUCTURED,CORPUS_MATCH`, send with structured declaration → structured wins for ledger (first advisory), corpus advisory also present
- `dispatchWithoutCorpusMatch_detectSource` — channel without governance-layers → `governance:detect` source, natural score (baseline unchanged)

## Scope boundaries

**In scope:**
- `GovernanceExtractionLayer` gains `NLP_AUDIT` and `CORPUS_MATCH`
- CORPUS_MATCH tag-upgrade behavior in `GovernanceActDetector`
- `ChannelConfig.governanceLayers` first-class YAML property
- `ChannelConfigBootstrap` mapping and drift detection
- CLAUDE.md documentation update
- Unit and integration tests

**Out of scope:**
- NLP_AUDIT behavior (needs LLM verification SPI — separate issue)
- CORPUS_MATCH as a separate matching strategy (future, when NLP_DETECT gets LLM)
- REST endpoint for governance layer management (covered by existing `setGovernanceLayers` MCP tool)
- DB migration (uses policyOverrides, no new column)

## References

- [Issue #550](https://github.com/casehubio/qhorus/issues/550) — this issue
- [Issue #554](https://github.com/casehubio/qhorus/issues/554) — baseline + MCP_STRUCTURED (landed)
- [Issue #553](https://github.com/casehubio/qhorus/issues/553) — NLP_DETECT baseline (landed)
- [Issue #547](https://github.com/casehubio/qhorus/issues/547) — variation corpus infrastructure (landed)
- `runtime-core/.../governance/GovernanceActDetector.java` — NLP detection POJO
- `runtime-core/.../governance/GovernanceActMatchingService.java` — matching service (delegates to UnifiedTemplateRegistry)
- `runtime-core/.../config/QhorusConfig.java:47-104` — ChannelConfig interface
- `runtime/.../channel/ChannelConfigBootstrap.java` — YAML channel bootstrap + drift detection
- `api/.../governance/GovernanceExtractionLayer.java` — extraction layer enum
- `docs/specs/issue-554-governance-extraction-policy/2026-11-30-governance-extraction-policy-design.md` — #554 design spec

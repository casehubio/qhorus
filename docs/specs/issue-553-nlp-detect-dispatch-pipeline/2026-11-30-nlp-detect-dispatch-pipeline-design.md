# NLP_DETECT Baseline — Dispatch Pipeline Integration

## Overview

Wire governance act detection as a dispatch-time step in `MessageService.dispatch()`. This is the always-on NLP_DETECT baseline from the composable extraction architecture (#550). It runs against persisted prose on every message, detects governance acts (declared or implicit), records them in the ledger template fields, and flags gaps between detected intent and structured state.

## Architecture

### Detection flow

```
dispatch() → persist message
           → GovernanceActDetector.detect(content, type, sender, channelId)
              ├── corpus match (regex, score=1.0)
              ├── NLP structural match (score=0.5–0.99) ─┐
              ├── embedding rescue (score varies)        ├─ via AdaptiveTemplateRegistry
              ├── LLM classification (score=0.1–0.5)   ─┘
              └── gap check (implicit templates only)
           → merge advisories into advisory list
           → LedgerWriteService.record(advisories) → template fields populated
           → observer dispatch (existing)
```

### Key components

**`GovernanceActDetector`** (runtime-core POJO) — the detection engine. Constructor takes `GovernanceActMatchingService` and `CommitmentStore`. Method: `detect(String content, MessageType type, String sender, UUID channelId) → List<DispatchAdvisory>`.

**`CdiGovernanceActDetector`** (runtime CDI wrapper) — `@ApplicationScoped`, injects dependencies.

**`GovernanceCorpusRegistryProducer`** — changes from producing `InMemoryTemplateRegistry` to `AdaptiveTemplateRegistry` when `casehub-platform-template-registry-llm` is on classpath. Graceful degradation: without the LLM module, falls back to `InMemoryTemplateRegistry` (corpus-only, no LLM/embedding).

### Detection logic

1. **Template matching:** Call `matchingService.match(content, messageType)`. The matching service delegates to whichever registry is produced (InMemory or Adaptive).

2. **On Matched:** Produce a `DispatchAdvisory` with evidence:
   ```json
   {
     "template_namespace": "governance:task",
     "template_name": "assignment",
     "template_fields": "{\"task\": \"bug-fix\", \"assignee\": \"agent-alpha\"}",
     "template_score": 1.0
   }
   ```
   `LedgerWriteService.record()` already scans for these keys and populates the `MessageLedgerEntry` template fields.

3. **On NearMiss:** Produce ADVISORY-severity advisory with `suggestedTemplate` and `suggestedFormat` in evidence (from #544).

4. **On Unmatched + applicable templates:** The `AdaptiveTemplateRegistry` cascade handles this transparently — if corpus fails, NLP structural, embedding, and LLM tiers fire automatically. The registry returns a `Matched` with a lower score if any tier succeeds.

5. **Gap detection:** When template match is `implicit_commitment` or `implicit_agreement` (from `governance:implicit` namespace), check `CommitmentStore` for open commitments by the sender in the channel. If none found, produce ADVISORY-severity advisory:
   ```json
   {
     "gap": "implicit_commitment_without_record",
     "detectedTemplate": "implicit_commitment",
     "sender": "agent-alpha",
     "channelId": "..."
   }
   ```

### LLM gating

LLM inference is expensive. The `AdaptiveTemplateRegistry` cascade fires automatically when earlier tiers fail, but the detection step itself gates on:
- Content is non-null and non-blank
- `resolveNamespaces(messageType)` returns a non-empty set (message type has applicable governance templates)

This means STATUS/EVENT messages with no applicable templates skip the entire cascade.

### Score semantics

`templateScore` in the ledger entry distinguishes detection confidence:
- **1.0** — corpus regex match (complete match, highest confidence)
- **0.5–0.99** — NLP structural match (lemma-based, good confidence)
- **0.1–0.5** — LLM classification (inference-based, lower confidence)

Consumers can filter ledger queries by score threshold to control precision vs recall.

## Changes

### New files

| File | Module | Description |
|------|--------|-------------|
| `GovernanceActDetector.java` | runtime-core | POJO detection engine |
| `CdiGovernanceActDetector.java` | runtime/cdi | CDI wrapper |
| `GovernanceActDetectorTest.java` | runtime-core (test) | CDI-free unit tests |

### Modified files

| File | Change |
|------|--------|
| `MessageService.java` | Add post-persist call to `GovernanceActDetector.detect()`, merge advisories |
| `GovernanceCorpusRegistryProducer.java` | Conditional AdaptiveTemplateRegistry production |
| `GovernanceActMatchingObserver.java` | **Delete** — replaced by dispatch-time detection |
| `GovernanceActMatchingObserverTest.java` | **Delete** — replaced by detector tests |
| `CdiGovernanceActMatchingService.java` | Inject `UnifiedTemplateRegistry` (wider type to accept Adaptive) |
| `GovernanceActMatchingService.java` | Accept `UnifiedTemplateRegistry` (already does) |

### Not changed

- `LedgerWriteService.record()` — already handles template evidence keys
- `PlaybookProtocolOutput` — already handles NearMiss evidence (#544)
- Corpus YAML files — already fixed (#549)
- `PatternDiscriminator` — already filters weak patterns (#549)

## Testing

- **CDI-free unit tests** for `GovernanceActDetector`: matched → advisory with evidence, NearMiss → advisory with guidance, Unmatched → empty, implicit match without commitment → gap advisory, implicit match with commitment → no gap advisory
- **Integration test** replacing `GovernanceActMatchingObserverTest`: dispatch a COMMAND with assignment content → verify ledger entry has template fields populated via advisory pathway
- **Gap detection test**: dispatch STATUS with "I'll handle the deployment" content → verify gap advisory produced (no commitment record for sender)

## Configuration

No new configuration. The detection is always-on (baseline). LLM fallback activates by classpath presence of `casehub-platform-template-registry-llm`. The existing `casehub.qhorus.governance.matching.enabled` config disables the entire detection pipeline.

## References

- `MessageService.dispatch()` lines 324–611 — advisory collection and ledger recording
- `LedgerWriteService.record()` advisory overload — template field extraction from evidence
- `GovernanceActMatchingObserver.java` — existing observer being replaced
- `AdaptiveTemplateRegistry.java` (platform) — cascading match tiers
- `LlmAdaptiveFallback.java` (platform) — LLM classification backend
- `CommitmentStore.findOpenByObligor()` — gap detection query
- `BuiltInGovernanceActs.IMPLICIT_COMMITMENT/IMPLICIT_AGREEMENT` — gap-eligible templates
- Issue #550 — composable extraction policy (this is the baseline layer)
- Issue #546 — ledger template fields
- Issue #549 — PatternDiscriminator and complete-match mode
- Issue #544 — NearMiss guidance in DispatchAdvisory evidence

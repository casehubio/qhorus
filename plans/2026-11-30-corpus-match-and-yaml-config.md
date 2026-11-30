# CORPUS_MATCH + YAML Config Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #550 — configurable governance act extraction policy per channel
**Issue group:** #550

**Goal:** Add `CORPUS_MATCH` and `NLP_AUDIT` enum values to `GovernanceExtractionLayer`, wire CORPUS_MATCH tag-upgrade behavior into `GovernanceActDetector`, and add a first-class `governanceLayers` YAML property to `ChannelConfig` with bootstrap mapping and drift detection.

**Architecture:** CORPUS_MATCH uses the same `GovernanceActMatchingService.match()` call as NLP_DETECT but upgrades the result's source to `governance:corpus` and score to 1.0 (deterministic confidence) when the layer is enabled on the channel. NLP_AUDIT is a declared-but-deferred enum value. The first-class YAML property maps to `policyOverrides` internally — no DB migration.

**Tech Stack:** Java 21, Quarkus 3.32.2, existing GovernanceActDetector/GovernanceActMatchingService

## Global Constraints

- No DB migration — governance layers use `Channel.policyOverrides` (Map<String, String>)
- `GovernanceExtractionLayer.fromCsv()` already skips unknown values gracefully — new enum values are backward-compatible
- CDI-free unit tests for runtime-core POJOs; `@QuarkusTest` with `QuarkusTransaction.requiringNew()` for integration tests
- NLP_AUDIT is enum-only — no behavioral wiring in this issue

---

## Batch 1: Enum expansion + CORPUS_MATCH detector behavior

### Task 1: Add enum values and wire CORPUS_MATCH in GovernanceActDetector

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java`
- Modify: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`
- Modify: `api/src/test/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayerTest.java`
- Modify: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java`

**Interfaces:**
- Consumes: `GovernanceExtractionLayer.MCP_STRUCTURED` (existing)
- Produces: `GovernanceExtractionLayer.CORPUS_MATCH`, `GovernanceExtractionLayer.NLP_AUDIT`
- Produces: `GovernanceActDetector` advisory with source `governance:corpus` and score 1.0 when CORPUS_MATCH is enabled

- [ ] **Step 1: Write failing tests for new enum values**

Add to `api/src/test/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayerTest.java`:

```java
@Test
void fromCsv_corpusMatch() {
    Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("CORPUS_MATCH");
    assertThat(layers).containsExactly(GovernanceExtractionLayer.CORPUS_MATCH);
}

@Test
void fromCsv_nlpAudit() {
    Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("NLP_AUDIT");
    assertThat(layers).containsExactly(GovernanceExtractionLayer.NLP_AUDIT);
}

@Test
void fromCsv_multipleLayers() {
    Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("MCP_STRUCTURED,CORPUS_MATCH");
    assertThat(layers).containsExactlyInAnyOrder(
            GovernanceExtractionLayer.MCP_STRUCTURED,
            GovernanceExtractionLayer.CORPUS_MATCH);
}

@Test
void toCsv_allLayers_sorted() {
    Set<GovernanceExtractionLayer> layers = java.util.EnumSet.allOf(GovernanceExtractionLayer.class);
    String csv = GovernanceExtractionLayer.toCsv(layers);
    assertThat(csv).isEqualTo("CORPUS_MATCH,MCP_STRUCTURED,NLP_AUDIT");
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceExtractionLayerTest -pl api -Dno-format`
Expected: Compilation failure (CORPUS_MATCH and NLP_AUDIT don't exist)

- [ ] **Step 3: Add enum values**

Modify `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java`:

Change:
```java
public enum GovernanceExtractionLayer {
    MCP_STRUCTURED;
```

To:
```java
public enum GovernanceExtractionLayer {
    MCP_STRUCTURED,
    NLP_AUDIT,
    CORPUS_MATCH;
```

- [ ] **Step 4: Run enum tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceExtractionLayerTest -pl api -Dno-format`
Expected: All PASS

- [ ] **Step 5: Write failing tests for CORPUS_MATCH detector behavior**

Add to `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java`:

Add import at top of file:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
```

Add tests:
```java
@Test
void corpusMatch_upgradesSourceAndScore() {
    var detector = detectorWithCorpus();
    var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.CORPUS_MATCH);

    var advisories = detector.detect(
            "assigning bug-fix-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            null, enabledLayers);

    assertThat(advisories).isNotEmpty();
    var advisory = advisories.stream()
            .filter(a -> a.evidence().containsKey("template_name"))
            .findFirst();
    assertThat(advisory).isPresent();
    assertThat(advisory.get().source()).isEqualTo("governance:corpus");
    assertThat(advisory.get().evidence().get("template_score")).isEqualTo(1.0);
    assertThat(advisory.get().evidence()).containsEntry("template_name", "assignment");
}

@Test
void corpusMatch_notEnabled_usesDetectSource() {
    var detector = detectorWithCorpus();

    var advisories = detector.detect(
            "assigning bug-fix-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            null, java.util.Set.of());

    assertThat(advisories).isNotEmpty();
    var advisory = advisories.stream()
            .filter(a -> a.evidence().containsKey("template_name"))
            .findFirst();
    assertThat(advisory).isPresent();
    assertThat(advisory.get().source()).isEqualTo("governance:detect");
}

@Test
void corpusMatch_withStructured_bothPresent() {
    var detector = detectorWithCorpus();
    var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
            "governance:task", "assignment",
            Map.of("task", "bug-123", "assignee", "agent-alpha"));
    var enabledLayers = java.util.Set.of(
            GovernanceExtractionLayer.MCP_STRUCTURED,
            GovernanceExtractionLayer.CORPUS_MATCH);

    var advisories = detector.detect(
            "assigning bug-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            structured, enabledLayers);

    var sources = advisories.stream().map(a -> a.source()).toList();
    assertThat(sources).contains("governance:structured", "governance:corpus");
    assertThat(sources).doesNotContain("governance:detect");
}

@Test
void corpusMatch_withStructured_mismatchDetected() {
    var detector = detectorWithCorpus();
    var structured = new io.casehub.qhorus.api.governance.StructuredDeclaration(
            "governance:review", "review_request", Map.of());
    var enabledLayers = java.util.Set.of(
            GovernanceExtractionLayer.MCP_STRUCTURED,
            GovernanceExtractionLayer.CORPUS_MATCH);

    var advisories = detector.detect(
            "assigning bug-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            structured, enabledLayers);

    assertThat(advisories.stream().filter(a -> "governance:mismatch".equals(a.source()))
            .findFirst()).isPresent();
}

@Test
void nlpAudit_noEffect() {
    var detector = detectorWithCorpus();
    var enabledLayers = java.util.Set.of(GovernanceExtractionLayer.NLP_AUDIT);

    var advisories = detector.detect(
            "assigning bug-fix-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            null, enabledLayers);

    assertThat(advisories).isNotEmpty();
    var advisory = advisories.stream()
            .filter(a -> a.evidence().containsKey("template_name"))
            .findFirst();
    assertThat(advisory).isPresent();
    assertThat(advisory.get().source()).isEqualTo("governance:detect");
}
```

- [ ] **Step 6: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorTest -pl runtime-core -Dno-format`
Expected: Test failures (CORPUS_MATCH not handled yet — produces `governance:detect` instead of `governance:corpus`)

- [ ] **Step 7: Implement CORPUS_MATCH tag upgrade in GovernanceActDetector**

Modify `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`:

Add constant after the existing `MISMATCH_SOURCE`:
```java
private static final String CORPUS_SOURCE = "governance:corpus";
```

Replace the content matching block in `detect()` (lines 56-71). Change:
```java
        if (content != null && !content.isBlank()) {
            GovernanceActMatch result = matchingService.match(content, type);
            switch (result) {
                case GovernanceActMatch.Matched m -> {
                    advisories.add(matchedAdvisory(m));
                    if (IMPLICIT_NAMESPACE.equals(m.namespace())) {
                        checkGap(m, sender, channelId, advisories);
                    }
                    if (structuredAdvisory != null) {
                        checkMismatch(structured, m, advisories);
                    }
                }
                case GovernanceActMatch.NearMiss n -> advisories.add(nearMissAdvisory(n));
                case GovernanceActMatch.Unmatched u -> {}
            }
        }
```

To:
```java
        if (content != null && !content.isBlank()) {
            GovernanceActMatch result = matchingService.match(content, type);
            switch (result) {
                case GovernanceActMatch.Matched m -> {
                    if (enabledLayers.contains(io.casehub.qhorus.api.governance.GovernanceExtractionLayer.CORPUS_MATCH)) {
                        advisories.add(corpusAdvisory(m));
                    } else {
                        advisories.add(matchedAdvisory(m));
                    }
                    if (IMPLICIT_NAMESPACE.equals(m.namespace())) {
                        checkGap(m, sender, channelId, advisories);
                    }
                    if (structuredAdvisory != null) {
                        checkMismatch(structured, m, advisories);
                    }
                }
                case GovernanceActMatch.NearMiss n -> advisories.add(nearMissAdvisory(n));
                case GovernanceActMatch.Unmatched u -> {}
            }
        }
```

Add the `corpusAdvisory` helper method after `structuredAdvisory()`:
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

- [ ] **Step 8: Run all detector tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorTest -pl runtime-core -Dno-format`
Expected: All PASS (existing + new tests)

- [ ] **Step 9: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java \
        api/src/test/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayerTest.java \
        runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java
git commit -m "feat(#550): add CORPUS_MATCH and NLP_AUDIT enum values, wire tag-upgrade behavior

GovernanceExtractionLayer gains CORPUS_MATCH and NLP_AUDIT values.
GovernanceActDetector upgrades matched results to source
'governance:corpus' with score 1.0 when CORPUS_MATCH is enabled.
NLP_AUDIT is enum-only (behavior deferred).

Refs #550"
```

## Batch 2: YAML config property + integration tests + CLAUDE.md

### Task 2: First-class governanceLayers on ChannelConfig with bootstrap and drift detection

**Files:**
- Modify: `runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java`
- Modify: `runtime/src/main/java/io/casehub/qhorus/runtime/channel/ChannelConfigBootstrap.java`
- Modify: `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorIntegrationTest.java`

**Interfaces:**
- Consumes: `GovernanceExtractionLayer` enum (Task 1)
- Consumes: `GovernanceLayerResolver.resolve(Channel)` (existing)
- Produces: `ChannelConfig.governanceLayers()` → `Optional<List<GovernanceExtractionLayer>>`
- Produces: Bootstrap mapping to policyOverrides key `governance-layers`
- Produces: Drift detection for governance layers

- [ ] **Step 1: Write failing integration tests**

Add to `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorIntegrationTest.java`:

Add import:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
```

Add tests:
```java
@Test
void dispatchWithCorpusMatch_upgradesScore() {
    String channelName = "test-corpus-" + UUID.randomUUID().toString().substring(0, 8);

    var channel = QuarkusTransaction.requiringNew().call(() -> {
        var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
        return channelService.setPolicyOverrides(ch.id(),
                java.util.Map.of("governance-layers", "CORPUS_MATCH"));
    });

    var result = QuarkusTransaction.requiringNew().call(() ->
            messageService.dispatch(MessageDispatch.builder()
                    .channelId(channel.id())
                    .sender("agent-tester")
                    .type(MessageType.COMMAND)
                    .content("assigning security-audit to agent-alpha")
                    .actorType(ActorType.AGENT)
                    .build()));

    QuarkusTransaction.requiringNew().run(() -> {
        var entry = ledgerRepo.findByMessageId(result.messageId());
        assertTrue(entry.isPresent());
        var e = entry.get();
        assertEquals("governance:task", e.templateNamespace);
        assertEquals("assignment", e.templateName);
        assertEquals(1.0, e.templateScore, 0.001);
    });
}

@Test
void dispatchWithCorpusMatchAndStructured_bothPresent() {
    String channelName = "test-both-" + UUID.randomUUID().toString().substring(0, 8);

    var channel = QuarkusTransaction.requiringNew().call(() -> {
        var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
        return channelService.setPolicyOverrides(ch.id(),
                java.util.Map.of("governance-layers", "MCP_STRUCTURED,CORPUS_MATCH"));
    });

    var result = QuarkusTransaction.requiringNew().call(() -> {
        structuredDeclarationHolder.set(
                new io.casehub.qhorus.api.governance.StructuredDeclaration(
                        "governance:task", "assignment",
                        java.util.Map.of("task", "bug-123", "assignee", "agent-alpha")));
        try {
            return messageService.dispatch(MessageDispatch.builder()
                    .channelId(channel.id())
                    .sender("agent-tester")
                    .type(MessageType.COMMAND)
                    .content("assigning bug-123 to agent-alpha")
                    .actorType(ActorType.AGENT)
                    .build());
        } finally {
            structuredDeclarationHolder.clear();
        }
    });

    QuarkusTransaction.requiringNew().run(() -> {
        var entry = ledgerRepo.findByMessageId(result.messageId());
        assertTrue(entry.isPresent());
        var e = entry.get();
        assertEquals("governance:task", e.templateNamespace);
        assertEquals("assignment", e.templateName);
        assertEquals(1.0, e.templateScore, 0.001);
    });

    assertThat(result.advisories().stream().map(a -> a.source()).toList())
            .contains("governance:structured", "governance:corpus");
}

@Test
void dispatchWithoutCorpusMatch_detectSource() {
    String channelName = "test-baseline-" + UUID.randomUUID().toString().substring(0, 8);

    var channel = QuarkusTransaction.requiringNew().call(() ->
            channelService.create(ChannelCreateRequest.builder(channelName).build()));

    var result = QuarkusTransaction.requiringNew().call(() ->
            messageService.dispatch(MessageDispatch.builder()
                    .channelId(channel.id())
                    .sender("agent-tester")
                    .type(MessageType.COMMAND)
                    .content("assigning security-audit to agent-alpha")
                    .actorType(ActorType.AGENT)
                    .build()));

    assertThat(result.advisories().stream()
            .filter(a -> "governance:corpus".equals(a.source()))
            .findFirst()).isEmpty();

    assertThat(result.advisories().stream()
            .filter(a -> "governance:detect".equals(a.source()))
            .findFirst()).isPresent();
}
```

- [ ] **Step 2: Run integration tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorIntegrationTest -pl runtime -Dno-format`
Expected: Test failures (`dispatchWithCorpusMatch_upgradesScore` may already pass after Task 1 since the detector is already wired — verify)

- [ ] **Step 3: Add governanceLayers to ChannelConfig**

Modify `runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java`. Add after `Optional<Boolean> trackDelivery();` (line 81):

```java
        Optional<List<GovernanceExtractionLayer>> governanceLayers();
```

Add import at top of file:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
```

- [ ] **Step 4: Wire ChannelConfigBootstrap.toRequest() to map governanceLayers**

Modify `runtime/src/main/java/io/casehub/qhorus/runtime/channel/ChannelConfigBootstrap.java`.

Add import:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
import java.util.EnumSet;
import java.util.HashMap;
```

In `toRequest()`, replace lines 86-87:
```java
        if (!cfg.policyOverrides().isEmpty())
            builder.policyOverrides(cfg.policyOverrides());
```

With a combined merge that handles both policyOverrides and governanceLayers, with governanceLayers taking precedence:
```java
        var mergedOverrides = new HashMap<>(cfg.policyOverrides());
        cfg.governanceLayers().ifPresent(layers -> {
            if (!layers.isEmpty()) {
                mergedOverrides.put("governance-layers",
                        GovernanceExtractionLayer.toCsv(EnumSet.copyOf(layers)));
            }
        });
        if (!mergedOverrides.isEmpty()) {
            builder.policyOverrides(mergedOverrides);
        }
```

- [ ] **Step 5: Add drift detection for governanceLayers**

In `detectDrift()`, add after the `cfg.policyOverrides()` drift check (after line 237):

```java
        cfg.governanceLayers().ifPresent(declared -> {
            var expected = declared.isEmpty() ? java.util.Set.<GovernanceExtractionLayer>of()
                    : java.util.EnumSet.copyOf(declared);
            var current = io.casehub.qhorus.runtime.governance.GovernanceLayerResolver.resolve(existing);
            if (!expected.equals(current)) {
                drifts.add(new ChannelDrift(name, "governanceLayers",
                        GovernanceExtractionLayer.toCsv(expected),
                        GovernanceExtractionLayer.toCsv(current)));
            }
        });
```

- [ ] **Step 6: Run integration tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorIntegrationTest -pl runtime -Dno-format`
Expected: All PASS

- [ ] **Step 7: Run full build**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install -Dno-format`
Expected: BUILD SUCCESS

- [ ] **Step 8: Update CLAUDE.md**

Add a section documenting the governance extraction layer system to CLAUDE.md, in the project structure area near the governance-related documentation. Add after the `GovernanceActDetector` documentation block:

```markdown
- **Governance extraction layers (#550):** `GovernanceExtractionLayer` enum (`MCP_STRUCTURED`, `NLP_AUDIT`, `CORPUS_MATCH`) in `api/governance/`. Per-channel configuration via `Channel.policyOverrides` key `governance-layers` (CSV). `GovernanceLayerResolver` resolves enabled layers from channel. `GovernanceActDetector.detect()` 6-arg overload accepts `StructuredDeclaration` and `Set<GovernanceExtractionLayer>`. When `CORPUS_MATCH` is enabled, matched results use source `governance:corpus` with score 1.0 (tag-upgrade pattern — same matching, deterministic confidence). When `MCP_STRUCTURED` is enabled with a `StructuredDeclaration`, produces source `governance:structured` with score 1.0. Mismatch detection compares structured vs NLP/corpus template names → `governance:mismatch` WARNING. `NLP_AUDIT` is enum-only (behavior deferred). First-class YAML property: `ChannelConfig.governanceLayers()` mapped by `ChannelConfigBootstrap` with drift detection. MCP tools: `setGovernanceLayers(channelId, layers)`, `getGovernanceLayers(channelId)`. Refs #550, #554, #553.
```

- [ ] **Step 9: Commit**

```bash
git add runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/channel/ChannelConfigBootstrap.java \
        runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorIntegrationTest.java \
        CLAUDE.md
git commit -m "feat(#550): first-class governanceLayers YAML property with bootstrap and drift detection

ChannelConfig gains governanceLayers() property. ChannelConfigBootstrap
maps it to policyOverrides key 'governance-layers', taking precedence
over raw policyOverrides when both are set. Drift detection compares
declared layers against GovernanceLayerResolver.resolve(). Integration
tests verify CORPUS_MATCH tag-upgrade through the full dispatch pipeline.

Refs #550"
```

## References

- [2026-11-30-configurable-governance-extraction-policy-design.md] — design spec this plan implements
- `api/.../governance/GovernanceExtractionLayer.java` — extraction layer enum
- `runtime-core/.../governance/GovernanceActDetector.java:44-73` — 6-arg detect() with content matching block
- `runtime-core/.../governance/GovernanceActMatchingService.java:25-62` — matching service (UnifiedTemplateRegistry delegate)
- `runtime-core/.../config/QhorusConfig.java:47-104` — ChannelConfig interface
- `runtime/.../channel/ChannelConfigBootstrap.java:66-104` — toRequest() mapping
- `runtime/.../channel/ChannelConfigBootstrap.java:125-240` — detectDrift()
- `runtime/.../governance/GovernanceActDetectorIntegrationTest.java` — integration test suite
- [GitHub #550](https://github.com/casehubio/qhorus/issues/550) — focal issue
- [GitHub #554](https://github.com/casehubio/qhorus/issues/554) — baseline framework (landed)

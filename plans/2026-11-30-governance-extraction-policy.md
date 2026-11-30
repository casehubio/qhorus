# Governance Extraction Channel Policy Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #554 — governanceExtraction channel policy — baseline + MCP_STRUCTURED
**Issue group:** #554

**Goal:** Add per-channel composable governance extraction layers, starting with MCP_STRUCTURED as the first opt-in layer alongside the always-on NLP_DETECT baseline.

**Architecture:** Governance layers are configured per-channel via the existing `policyOverrides` mechanism (key `governance-layers`, CSV value). MCP_STRUCTURED lets agents declare governance acts explicitly via `send_message` params (`template`, `templateFields`), producing advisories with score 1.0 that flow through the same ledger population path as NLP_DETECT. When both paths fire, mismatch detection compares template names and flags differences as WARNING advisories.

**Tech Stack:** Java 21, Quarkus 3.32.2, CDI `@RequestScoped`, existing GovernanceActDetector/GovernanceActMatchingService

## Global Constraints

- No DB migration — governance layers use `Channel.policyOverrides` (Map<String, String>)
- `MessageDispatch` record is NOT modified — structured declarations flow via `@RequestScoped` holder
- NLP_DETECT baseline always runs (no channel-scoping for baseline)
- Template validation uses `GovernanceActCatalogue.findByQualifiedName()`
- All new types in `api/` module; all new CDI beans in `runtime/`; POJOs in `runtime-core/`
- CDI-free unit tests for runtime-core POJOs; `@QuarkusTest` with `QuarkusTransaction.requiringNew()` for integration tests

---

## Batch 1: Foundation — enum, record, resolver, and unit tests

### Task 1: GovernanceExtractionLayer enum + StructuredDeclaration record + GovernanceLayerResolver

**Files:**
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/StructuredDeclaration.java`
- Create: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceLayerResolver.java`
- Test: `api/src/test/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayerTest.java`
- Test: `api/src/test/java/io/casehub/qhorus/api/governance/StructuredDeclarationTest.java`
- Test: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceLayerResolverTest.java`

**Interfaces:**
- Produces: `GovernanceExtractionLayer.fromCsv(String) → Set<GovernanceExtractionLayer>`
- Produces: `GovernanceExtractionLayer.toCsv(Set<GovernanceExtractionLayer>) → String`
- Produces: `StructuredDeclaration(String namespace, String templateName, Map<String, String> fields)`
- Produces: `GovernanceLayerResolver.resolve(Channel) → Set<GovernanceExtractionLayer>`

- [ ] **Step 1: Write failing tests for GovernanceExtractionLayer**

Create `api/src/test/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayerTest.java`:

```java
package io.casehub.qhorus.api.governance;

import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThat;

class GovernanceExtractionLayerTest {

    @Test
    void fromCsv_singleLayer() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("MCP_STRUCTURED");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void fromCsv_emptyString_returnsEmptySet() {
        assertThat(GovernanceExtractionLayer.fromCsv("")).isEmpty();
        assertThat(GovernanceExtractionLayer.fromCsv(null)).isEmpty();
    }

    @Test
    void fromCsv_unknownLayerSkipped() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv("MCP_STRUCTURED,FUTURE_LAYER");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void fromCsv_whitespaceHandling() {
        Set<GovernanceExtractionLayer> layers = GovernanceExtractionLayer.fromCsv(" MCP_STRUCTURED , ");
        assertThat(layers).containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void toCsv_roundTrips() {
        Set<GovernanceExtractionLayer> layers = Set.of(GovernanceExtractionLayer.MCP_STRUCTURED);
        String csv = GovernanceExtractionLayer.toCsv(layers);
        assertThat(csv).isEqualTo("MCP_STRUCTURED");
        assertThat(GovernanceExtractionLayer.fromCsv(csv)).isEqualTo(layers);
    }
}
```

- [ ] **Step 2: Write failing tests for StructuredDeclaration**

Create `api/src/test/java/io/casehub/qhorus/api/governance/StructuredDeclarationTest.java`:

```java
package io.casehub.qhorus.api.governance;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StructuredDeclarationTest {

    @Test
    void construction_withAllFields() {
        var decl = new StructuredDeclaration("governance:task", "assignment",
                Map.of("task", "bug-123", "assignee", "agent-alpha"));
        assertThat(decl.namespace()).isEqualTo("governance:task");
        assertThat(decl.templateName()).isEqualTo("assignment");
        assertThat(decl.fields()).containsEntry("task", "bug-123");
    }

    @Test
    void construction_nullNamespaceAllowed() {
        var decl = new StructuredDeclaration(null, "assignment", Map.of());
        assertThat(decl.namespace()).isNull();
    }

    @Test
    void construction_nullTemplateNameThrows() {
        assertThatThrownBy(() -> new StructuredDeclaration(null, null, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void construction_blankTemplateNameThrows() {
        assertThatThrownBy(() -> new StructuredDeclaration(null, "  ", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void construction_nullFieldsDefaultsToEmptyMap() {
        var decl = new StructuredDeclaration(null, "approval", null);
        assertThat(decl.fields()).isEmpty();
    }

    @Test
    void fields_areImmutable() {
        var fields = new java.util.HashMap<String, String>();
        fields.put("key", "value");
        var decl = new StructuredDeclaration(null, "test", fields);
        assertThatThrownBy(() -> decl.fields().put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
```

- [ ] **Step 3: Write failing tests for GovernanceLayerResolver**

Create `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceLayerResolverTest.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class GovernanceLayerResolverTest {

    @Test
    void resolve_emptyWhenNullChannel() {
        assertThat(GovernanceLayerResolver.resolve(null)).isEmpty();
    }

    @Test
    void resolve_emptyWhenNoPolicyOverrides() {
        Channel ch = Channel.builder("test").build();
        assertThat(GovernanceLayerResolver.resolve(ch)).isEmpty();
    }

    @Test
    void resolve_emptyWhenKeyAbsent() {
        Channel ch = Channel.builder("test")
                .policyOverrides(Map.of("other-key", "value"))
                .build();
        assertThat(GovernanceLayerResolver.resolve(ch)).isEmpty();
    }

    @Test
    void resolve_parsesCSV() {
        Channel ch = Channel.builder("test")
                .policyOverrides(Map.of("governance-layers", "MCP_STRUCTURED"))
                .build();
        assertThat(GovernanceLayerResolver.resolve(ch))
                .containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }

    @Test
    void resolve_ignoresUnknownLayers() {
        Channel ch = Channel.builder("test")
                .policyOverrides(Map.of("governance-layers", "MCP_STRUCTURED,FUTURE"))
                .build();
        assertThat(GovernanceLayerResolver.resolve(ch))
                .containsExactly(GovernanceExtractionLayer.MCP_STRUCTURED);
    }
}
```

- [ ] **Step 4: Run all tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceExtractionLayerTest,StructuredDeclarationTest -pl api -Dno-format`
Expected: Compilation failures (classes don't exist yet)

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceLayerResolverTest -pl runtime-core -Dno-format`
Expected: Compilation failures (class doesn't exist yet)

- [ ] **Step 5: Implement GovernanceExtractionLayer**

Create `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java`:

```java
package io.casehub.qhorus.api.governance;

import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

public enum GovernanceExtractionLayer {
    MCP_STRUCTURED;

    public static Set<GovernanceExtractionLayer> fromCsv(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        Set<GovernanceExtractionLayer> result = EnumSet.noneOf(GovernanceExtractionLayer.class);
        for (String token : csv.split(",")) {
            String trimmed = token.strip();
            if (trimmed.isEmpty()) continue;
            try {
                result.add(GovernanceExtractionLayer.valueOf(trimmed));
            } catch (IllegalArgumentException e) {
                java.util.logging.Logger.getLogger(GovernanceExtractionLayer.class.getName())
                        .warning("Unknown governance extraction layer: " + trimmed);
            }
        }
        return Set.copyOf(result);
    }

    public static String toCsv(Set<GovernanceExtractionLayer> layers) {
        if (layers == null || layers.isEmpty()) return "";
        return layers.stream()
                .sorted()
                .map(Enum::name)
                .collect(Collectors.joining(","));
    }
}
```

- [ ] **Step 6: Implement StructuredDeclaration**

Create `api/src/main/java/io/casehub/qhorus/api/governance/StructuredDeclaration.java`:

```java
package io.casehub.qhorus.api.governance;

import java.util.Map;

public record StructuredDeclaration(
        String namespace,
        String templateName,
        Map<String, String> fields) {

    public StructuredDeclaration {
        if (templateName == null || templateName.isBlank())
            throw new IllegalArgumentException("templateName is required");
        fields = fields != null ? Map.copyOf(fields) : Map.of();
    }
}
```

- [ ] **Step 7: Implement GovernanceLayerResolver**

Create `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceLayerResolver.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;

import java.util.Set;

public final class GovernanceLayerResolver {

    private static final String KEY = "governance-layers";

    private GovernanceLayerResolver() {}

    public static Set<GovernanceExtractionLayer> resolve(Channel channel) {
        if (channel == null || channel.policyOverrides() == null) return Set.of();
        String csv = channel.policyOverrides().get(KEY);
        if (csv == null || csv.isBlank()) return Set.of();
        return GovernanceExtractionLayer.fromCsv(csv);
    }
}
```

- [ ] **Step 8: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceExtractionLayerTest,StructuredDeclarationTest -pl api -Dno-format`
Expected: All PASS

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceLayerResolverTest -pl runtime-core -Dno-format`
Expected: All PASS

- [ ] **Step 9: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayer.java \
        api/src/main/java/io/casehub/qhorus/api/governance/StructuredDeclaration.java \
        api/src/test/java/io/casehub/qhorus/api/governance/GovernanceExtractionLayerTest.java \
        api/src/test/java/io/casehub/qhorus/api/governance/StructuredDeclarationTest.java \
        runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceLayerResolver.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceLayerResolverTest.java
git commit -m "feat: add GovernanceExtractionLayer, StructuredDeclaration, GovernanceLayerResolver

GovernanceExtractionLayer enum with fromCsv/toCsv for channel
policyOverrides parsing. StructuredDeclaration record for MCP boundary
declarations. GovernanceLayerResolver resolves enabled layers from
Channel.policyOverrides.

Refs #554"
```

## Batch 2: Detection — extend GovernanceActDetector with structured + mismatch comparison

### Task 2: GovernanceActDetector extended detect() + StructuredDeclarationHolder

**Files:**
- Modify: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/StructuredDeclarationHolder.java`
- Modify: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java`

**Interfaces:**
- Consumes: `GovernanceExtractionLayer` enum (Task 1)
- Consumes: `StructuredDeclaration` record (Task 1)
- Produces: `GovernanceActDetector.detect(String content, MessageType type, String sender, UUID channelId, StructuredDeclaration structured, Set<GovernanceExtractionLayer> enabledLayers) → List<DispatchAdvisory>`
- Produces: `StructuredDeclarationHolder.set(StructuredDeclaration)`, `.get() → StructuredDeclaration`, `.clear()`

- [ ] **Step 1: Write failing tests for the extended detect()**

Add to `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java`:

```java
@Test
void structured_producesAdvisoryWithScore1() {
    var detector = detectorWithCorpus();
    var structured = new StructuredDeclaration("governance:task", "assignment",
            Map.of("task", "bug-123", "assignee", "agent-alpha"));
    var enabledLayers = Set.of(GovernanceExtractionLayer.MCP_STRUCTURED);

    var advisories = detector.detect(
            "assigning bug-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            structured, enabledLayers);

    var structuredAdvisory = advisories.stream()
            .filter(a -> "governance:structured".equals(a.source()))
            .findFirst();
    assertThat(structuredAdvisory).isPresent();
    assertThat(structuredAdvisory.get().evidence().get("template_score")).isEqualTo(1.0);
    assertThat(structuredAdvisory.get().evidence().get("template_name")).isEqualTo("assignment");
    assertThat(structuredAdvisory.get().evidence().get("template_namespace")).isEqualTo("governance:task");
}

@Test
void structured_ignoredWhenLayerNotEnabled() {
    var detector = detectorWithCorpus();
    var structured = new StructuredDeclaration("governance:task", "assignment", Map.of());

    var advisories = detector.detect(
            "assigning bug-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            structured, Set.of());

    assertThat(advisories.stream()
            .filter(a -> "governance:structured".equals(a.source()))
            .findFirst()).isEmpty();
}

@Test
void mismatch_warningWhenTemplatesDiffer() {
    var detector = detectorWithCorpus();
    var structured = new StructuredDeclaration("governance:review", "review_request",
            Map.of());
    var enabledLayers = Set.of(GovernanceExtractionLayer.MCP_STRUCTURED);

    var advisories = detector.detect(
            "assigning bug-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            structured, enabledLayers);

    var mismatch = advisories.stream()
            .filter(a -> "governance:mismatch".equals(a.source()))
            .findFirst();
    assertThat(mismatch).isPresent();
    assertThat(mismatch.get().severity()).isEqualTo(Severity.WARNING);
    assertThat(mismatch.get().evidence()).containsKey("nlp_template");
    assertThat(mismatch.get().evidence()).containsKey("structured_template");
}

@Test
void noMismatch_whenTemplatesMatch() {
    var detector = detectorWithCorpus();
    var structured = new StructuredDeclaration("governance:task", "assignment",
            Map.of("task", "security-audit", "assignee", "agent-alpha"));
    var enabledLayers = Set.of(GovernanceExtractionLayer.MCP_STRUCTURED);

    var advisories = detector.detect(
            "assigning security-audit to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            structured, enabledLayers);

    assertThat(advisories.stream()
            .filter(a -> "governance:mismatch".equals(a.source()))
            .findFirst()).isEmpty();
    assertThat(advisories.stream()
            .filter(a -> "governance:structured".equals(a.source()))
            .findFirst()).isPresent();
    assertThat(advisories.stream()
            .filter(a -> "governance:detect".equals(a.source()))
            .findFirst()).isPresent();
}

@Test
void structured_standsAlone_whenNlpUnmatched() {
    var detector = detectorWithCorpus();
    var structured = new StructuredDeclaration("governance:task", "assignment",
            Map.of("task", "x", "assignee", "y"));
    var enabledLayers = Set.of(GovernanceExtractionLayer.MCP_STRUCTURED);

    var advisories = detector.detect(
            "processing step 3 of 5",
            MessageType.STATUS, "agent-tester", UUID.randomUUID(),
            structured, enabledLayers);

    assertThat(advisories).hasSize(1);
    assertThat(advisories.get(0).source()).isEqualTo("governance:structured");
}

@Test
void nlp_standsAlone_whenNoStructured() {
    var detector = detectorWithCorpus();

    var advisories = detector.detect(
            "assigning security-audit to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID(),
            null, Set.of());

    assertThat(advisories.stream()
            .filter(a -> "governance:structured".equals(a.source()))
            .findFirst()).isEmpty();
    assertThat(advisories.stream()
            .filter(a -> "governance:detect".equals(a.source()))
            .findFirst()).isPresent();
}

@Test
void existingDetect_delegatesToExtended() {
    var detector = detectorWithCorpus();
    var advisories = detector.detect(
            "assigning security-audit to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID());
    assertThat(advisories).isNotEmpty();
    assertThat(advisories.get(0).source()).isEqualTo("governance:detect");
}
```

Add imports at the top of the test class:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
import io.casehub.qhorus.api.governance.StructuredDeclaration;
import java.util.Set;
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorTest -pl runtime-core -Dno-format`
Expected: Compilation failure (new overload doesn't exist)

- [ ] **Step 3: Implement extended detect() on GovernanceActDetector**

Modify `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`:

Add imports:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
import io.casehub.qhorus.api.governance.StructuredDeclaration;
import java.util.Set;
```

Add new constants:
```java
private static final String STRUCTURED_SOURCE = "governance:structured";
private static final String MISMATCH_SOURCE = "governance:mismatch";
```

Add new overload and refactor existing detect() to delegate:

```java
public List<DispatchAdvisory> detect(String content, MessageType type,
                                      String sender, UUID channelId) {
    return detect(content, type, sender, channelId, null, Set.of());
}

public List<DispatchAdvisory> detect(String content, MessageType type,
                                      String sender, UUID channelId,
                                      StructuredDeclaration structured,
                                      Set<GovernanceExtractionLayer> enabledLayers) {
    List<DispatchAdvisory> advisories = new ArrayList<>(4);

    // MCP_STRUCTURED: when provided and layer is enabled, add advisory first (wins for ledger)
    DispatchAdvisory structuredAdvisory = null;
    if (structured != null && enabledLayers.contains(GovernanceExtractionLayer.MCP_STRUCTURED)) {
        structuredAdvisory = structuredAdvisory(structured);
        advisories.add(structuredAdvisory);
    }

    // NLP_DETECT: always runs
    if (content != null && !content.isBlank()) {
        GovernanceActMatch result = matchingService.match(content, type);
        switch (result) {
            case GovernanceActMatch.Matched m -> {
                advisories.add(matchedAdvisory(m));
                if (IMPLICIT_NAMESPACE.equals(m.namespace())) {
                    checkGap(m, sender, channelId, advisories);
                }
                // Mismatch comparison
                if (structuredAdvisory != null) {
                    checkMismatch(structured, m, advisories);
                }
            }
            case GovernanceActMatch.NearMiss n -> advisories.add(nearMissAdvisory(n));
            case GovernanceActMatch.Unmatched u -> {}
        }
    }

    return advisories;
}
```

Add helper methods:
```java
private DispatchAdvisory structuredAdvisory(StructuredDeclaration decl) {
    Map<String, Object> evidence = new LinkedHashMap<>();
    if (decl.namespace() != null) {
        evidence.put("template_namespace", decl.namespace());
    }
    evidence.put("template_name", decl.templateName());
    try {
        evidence.put("template_fields", objectMapper.writeValueAsString(decl.fields()));
    } catch (JsonProcessingException e) {
        evidence.put("template_fields", decl.fields().toString());
    }
    evidence.put("template_score", 1.0);
    return new DispatchAdvisory(STRUCTURED_SOURCE, Severity.ADVISORY,
            "Structured governance declaration: "
                    + (decl.namespace() != null ? decl.namespace() + ":" : "")
                    + decl.templateName(),
            evidence, SuggestedAction.LOG);
}

private void checkMismatch(StructuredDeclaration structured,
                            GovernanceActMatch.Matched nlpMatch,
                            List<DispatchAdvisory> advisories) {
    boolean nameMatches = structured.templateName().equals(nlpMatch.templateName());
    boolean nsMatches = structured.namespace() == null
            || structured.namespace().equals(nlpMatch.namespace());
    if (!nameMatches || !nsMatches) {
        String nlpQualified = nlpMatch.namespace() + ":" + nlpMatch.templateName();
        String structuredQualified = (structured.namespace() != null
                ? structured.namespace() + ":" : "") + structured.templateName();
        advisories.add(new DispatchAdvisory(MISMATCH_SOURCE, Severity.WARNING,
                "Governance mismatch: structured declares '" + structuredQualified
                        + "' but NLP detected '" + nlpQualified + "'",
                Map.of("structured_template", structuredQualified,
                       "nlp_template", nlpQualified,
                       "nlp_score", nlpMatch.score()),
                SuggestedAction.INVESTIGATE));
    }
}
```

Remove the old detect() body — it's now delegated.

- [ ] **Step 4: Create StructuredDeclarationHolder**

Create `runtime/src/main/java/io/casehub/qhorus/runtime/governance/StructuredDeclarationHolder.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.StructuredDeclaration;
import jakarta.enterprise.context.RequestScoped;

@RequestScoped
public class StructuredDeclarationHolder {

    private StructuredDeclaration declaration;

    public void set(StructuredDeclaration declaration) {
        this.declaration = declaration;
    }

    public StructuredDeclaration get() {
        return declaration;
    }

    public void clear() {
        this.declaration = null;
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorTest -pl runtime-core -Dno-format`
Expected: All PASS (including existing tests via delegation)

- [ ] **Step 6: Commit**

```bash
git add runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/governance/StructuredDeclarationHolder.java
git commit -m "feat: extend GovernanceActDetector with structured declarations and mismatch detection

New 6-arg detect() overload accepts StructuredDeclaration and enabled
layers. Produces 'governance:structured' advisories (score 1.0) and
'governance:mismatch' WARNING when NLP and structured disagree.
StructuredDeclarationHolder is @RequestScoped side-channel.

Refs #554"
```

## Batch 3: Wiring — connect pipeline + MCP boundary + MCP tools

### Task 3: Wire MessageService + CdiMessageService + QhorusTestHelper + MCP tools

**Files:**
- Modify: `runtime-core/src/main/java/io/casehub/qhorus/runtime/message/MessageService.java`
- Modify: `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiMessageService.java`
- Modify: `testing/src/main/java/io/casehub/qhorus/testing/QhorusTestHelper.java`
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/governance/GovernanceApi.java`
- Modify: `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorIntegrationTest.java`

**Interfaces:**
- Consumes: `GovernanceActDetector.detect(content, type, sender, channelId, structured, enabledLayers)` (Task 2)
- Consumes: `StructuredDeclarationHolder` (Task 2)
- Consumes: `GovernanceLayerResolver.resolve(Channel)` (Task 1)
- Produces: `QhorusTestHelper.sendMessage(..., template, templateFields)` — 15-param overload
- Produces: `GovernanceApi.setGovernanceLayers(UUID, String)` and `getGovernanceLayers(UUID)` MCP tools

- [ ] **Step 1: Write failing integration tests**

Add to `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorIntegrationTest.java`:

```java
@Inject io.casehub.qhorus.runtime.governance.StructuredDeclarationHolder structuredDeclarationHolder;

@Test
void dispatchWithStructuredDeclaration_populatesLedgerWithScore1() {
    String channelName = "test-structured-" + UUID.randomUUID().toString().substring(0, 8);

    var channel = QuarkusTransaction.requiringNew().call(() -> {
        var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
        return channelService.setPolicyOverrides(ch.id(),
                java.util.Map.of("governance-layers", "MCP_STRUCTURED"));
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
}

@Test
void dispatchWithMismatch_producesWarningAdvisory() {
    String channelName = "test-mismatch-" + UUID.randomUUID().toString().substring(0, 8);

    var channel = QuarkusTransaction.requiringNew().call(() -> {
        var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
        return channelService.setPolicyOverrides(ch.id(),
                java.util.Map.of("governance-layers", "MCP_STRUCTURED"));
    });

    var result = QuarkusTransaction.requiringNew().call(() -> {
        structuredDeclarationHolder.set(
                new io.casehub.qhorus.api.governance.StructuredDeclaration(
                        "governance:review", "review_request", java.util.Map.of()));
        try {
            return messageService.dispatch(MessageDispatch.builder()
                    .channelId(channel.id())
                    .sender("agent-tester")
                    .type(MessageType.COMMAND)
                    .content("assigning security-audit to agent-alpha")
                    .actorType(ActorType.AGENT)
                    .build());
        } finally {
            structuredDeclarationHolder.clear();
        }
    });

    assertThat(result.advisories()).anyMatch(a ->
            "governance:mismatch".equals(a.source()));
}

@Test
void dispatchWithoutLayer_ignoresStructured() {
    String channelName = "test-nolayer-" + UUID.randomUUID().toString().substring(0, 8);

    var channel = QuarkusTransaction.requiringNew().call(() ->
            channelService.create(ChannelCreateRequest.builder(channelName).build()));

    var result = QuarkusTransaction.requiringNew().call(() -> {
        structuredDeclarationHolder.set(
                new io.casehub.qhorus.api.governance.StructuredDeclaration(
                        "governance:task", "assignment", java.util.Map.of()));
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

    assertThat(result.advisories().stream()
            .filter(a -> "governance:structured".equals(a.source()))
            .findFirst()).isEmpty();
}
```

Add imports:
```java
import static org.assertj.core.api.Assertions.assertThat;
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorIntegrationTest -pl runtime -Dno-format`
Expected: Compilation failure or test failure (MessageService doesn't read the holder yet)

- [ ] **Step 3: Wire MessageService to read StructuredDeclarationHolder**

Modify `runtime-core/src/main/java/io/casehub/qhorus/runtime/message/MessageService.java`:

Add a field (after the existing `governanceActDetector` field around line 111):
```java
private java.util.function.Supplier<io.casehub.qhorus.api.governance.StructuredDeclaration> structuredDeclarationSupplier;
```

Add a setter (after `setGovernanceActDetector` around line 218):
```java
public void setStructuredDeclarationSupplier(
        java.util.function.Supplier<io.casehub.qhorus.api.governance.StructuredDeclaration> supplier) {
    this.structuredDeclarationSupplier = supplier;
}
```

Modify the governance detection block (around line 613-625). Replace the existing detection call:

```java
if (governanceActDetector != null && config.governance().matching().enabled()
        && dispatch.type() != MessageType.EVENT) {
    try {
        io.casehub.qhorus.api.governance.StructuredDeclaration structured = null;
        java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> enabledLayers = java.util.Set.of();
        if (structuredDeclarationSupplier != null) {
            structured = structuredDeclarationSupplier.get();
        }
        if (ch != null) {
            enabledLayers = io.casehub.qhorus.runtime.governance.GovernanceLayerResolver.resolve(ch);
        }
        var govAdvisories = governanceActDetector.detect(
                dispatch.content(), dispatch.type(), dispatch.sender(),
                dispatch.channelId(), structured, enabledLayers);
        if (!govAdvisories.isEmpty()) {
            advisories = new ArrayList<>(advisories);
            advisories.addAll(govAdvisories);
        }
    } catch (Exception e) {
        LOG.warnf(e, "Governance act detection failed for message in channel %s", dispatch.channelId());
    }
}
```

- [ ] **Step 4: Wire CdiMessageService to provide the supplier**

Modify `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiMessageService.java`:

Add `Instance<StructuredDeclarationHolder>` parameter to the constructor (after the `objectMapper` param):
```java
jakarta.enterprise.inject.Instance<io.casehub.qhorus.runtime.governance.StructuredDeclarationHolder> structuredDeclarationHolderInstance
```

After the `setGovernanceActDetector(...)` call (line 88-89), add:
```java
if (structuredDeclarationHolderInstance.isResolvable()) {
    setStructuredDeclarationSupplier(() -> {
        try {
            return structuredDeclarationHolderInstance.get().get();
        } catch (jakarta.enterprise.context.ContextNotActiveException e) {
            return null;
        }
    });
}
```

- [ ] **Step 5: Add template/templateFields to QhorusTestHelper.sendMessage()**

Modify `testing/src/main/java/io/casehub/qhorus/testing/QhorusTestHelper.java`:

Add injection field (near the other `@Inject` fields around line 89):
```java
@Inject jakarta.enterprise.inject.Instance<io.casehub.qhorus.runtime.governance.StructuredDeclarationHolder> structuredDeclarationHolderInstance;
@Inject io.casehub.qhorus.api.governance.GovernanceActCatalogue governanceActCatalogue;
```

Add a new 15-param overload. Keep the existing 13-param overload delegating with `null, null`:

After the existing `sendMessage` with 13 params (around line 494), change it to delegate:
```java
public DispatchResult sendMessage(String channelName, String sender,
                                  String type, String content,
                                  String payload, String correlationId,
                                  Long inReplyTo, List<String> artefactRefs,
                                  String target, String deadline,
                                  String subjectId, String causedByEntryId,
                                  String topic) {
    return sendMessage(channelName, sender, type, content, payload, correlationId,
            inReplyTo, artefactRefs, target, deadline, subjectId, causedByEntryId,
            topic, null, null);
}
```

Add the new 15-param overload. Copy the full body from the existing 13-param method, then add structured declaration handling before the dispatch call:

```java
public DispatchResult sendMessage(String channelName, String sender,
                                  String type, String content,
                                  String payload, String correlationId,
                                  Long inReplyTo, List<String> artefactRefs,
                                  String target, String deadline,
                                  String subjectId, String causedByEntryId,
                                  String topic,
                                  String template, String templateFields) {
    // ... existing validation and builder logic (unchanged) ...

    // NEW: structured declaration handling
    if (template != null && !template.isBlank()) {
        var templateOpt = governanceActCatalogue.findByQualifiedName(template);
        if (templateOpt.isEmpty()) {
            throw new IllegalArgumentException(
                    "Unknown governance template: '" + template
                            + "'. Use governanceNamespaces() to list available templates.");
        }
        var tmpl = templateOpt.get();
        Map<String, String> fields = Map.of();
        if (templateFields != null && !templateFields.isBlank()) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, String> parsed = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(templateFields, Map.class);
                fields = parsed;
            } catch (Exception e) {
                throw new IllegalArgumentException(
                        "Invalid templateFields JSON: " + e.getMessage());
            }
        }
        if (structuredDeclarationHolderInstance.isResolvable()) {
            structuredDeclarationHolderInstance.get().set(
                    new io.casehub.qhorus.api.governance.StructuredDeclaration(
                            tmpl.namespace(), tmpl.name(), fields));
        }
    }

    DispatchResult dispatchResult = messageDispatcher.dispatch(builder.build());

    // clear holder after dispatch
    if (template != null && !template.isBlank()
            && structuredDeclarationHolderInstance.isResolvable()) {
        structuredDeclarationHolderInstance.get().clear();
    }

    // ... existing artefact release logic (unchanged) ...

    return dispatchResult;
}
```

- [ ] **Step 6: Add MCP tools to GovernanceApi**

Modify `api/src/main/java/io/casehub/qhorus/api/spi/governance/GovernanceApi.java`:

Add import:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
```

Add methods:
```java
@PlatformMutation("Set governance extraction layers for a channel. Layers: MCP_STRUCTURED. Comma-separated.")
java.util.Set<GovernanceExtractionLayer> setGovernanceLayers(java.util.UUID channelId, String layers);

@PlatformQuery("Get governance extraction layers configured for a channel")
java.util.Set<GovernanceExtractionLayer> getGovernanceLayers(java.util.UUID channelId);
```

Implement in `QhorusTestHelper` (or the relevant GraphQL/MCP service implementation). Add methods near the channel management section:

```java
public Set<GovernanceExtractionLayer> setGovernanceLayers(UUID channelId, String layers) {
    Set<GovernanceExtractionLayer> parsed = GovernanceExtractionLayer.fromCsv(layers);
    String csv = GovernanceExtractionLayer.toCsv(parsed);
    channelManager.setPolicyOverrides(channelId,
            csv.isEmpty() ? Map.of("governance-layers", null) : Map.of("governance-layers", csv));
    return parsed;
}

public Set<GovernanceExtractionLayer> getGovernanceLayers(UUID channelId) {
    return channelStore.find(channelId)
            .map(GovernanceLayerResolver::resolve)
            .orElse(Set.of());
}
```

Add import:
```java
import io.casehub.qhorus.api.governance.GovernanceExtractionLayer;
import io.casehub.qhorus.runtime.governance.GovernanceLayerResolver;
```

- [ ] **Step 7: Run integration tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorIntegrationTest -pl runtime -Dno-format`
Expected: All PASS (existing + new tests)

- [ ] **Step 8: Run full build to verify no breakage**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install -Dno-format`
Expected: BUILD SUCCESS

- [ ] **Step 9: Commit**

```bash
git add runtime-core/src/main/java/io/casehub/qhorus/runtime/message/MessageService.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiMessageService.java \
        testing/src/main/java/io/casehub/qhorus/testing/QhorusTestHelper.java \
        api/src/main/java/io/casehub/qhorus/api/spi/governance/GovernanceApi.java \
        runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorIntegrationTest.java
git commit -m "feat: wire governance extraction policy through dispatch pipeline

MessageService reads StructuredDeclarationHolder and channel governance
layers, passing both to GovernanceActDetector.detect(). CdiMessageService
provides the supplier via Instance<StructuredDeclarationHolder>.
QhorusTestHelper.sendMessage() gains template/templateFields params.
MCP tools: setGovernanceLayers, getGovernanceLayers.

Refs #554"
```

## References

- [2026-11-30-governance-extraction-policy-design.md] — design spec this plan implements
- `runtime-core/.../governance/GovernanceActDetector.java` — NLP detection POJO
- `runtime/.../cdi/CdiMessageService.java:88-89` — detector wiring pattern
- `runtime-core/.../message/MessageService.java:613-625` — governance detection call site
- `runtime/.../governance/GovernanceActDetectorIntegrationTest.java` — integration test pattern
- `testing/.../QhorusTestHelper.java:494-606` — sendMessage MCP boundary
- `api/.../channel/Channel.java:39` — policyOverrides field
- `runtime-core/.../channel/ChannelService.java:271` — setPolicyOverrides merge semantics
- `runtime/.../identity/InboundTenancyContext.java` — @RequestScoped holder pattern
- [GitHub #554](https://github.com/casehubio/qhorus/issues/554) — focal issue
- [GitHub #550](https://github.com/casehubio/qhorus/issues/550) — composable policy design
- [GitHub #553](https://github.com/casehubio/qhorus/issues/553) — NLP_DETECT baseline (landed)

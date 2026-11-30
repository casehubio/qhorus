# NLP_DETECT Dispatch Pipeline Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #553 — Wire NLP_DETECT baseline into dispatch pipeline
**Issue group:** #553

**Goal:** Replace the post-dispatch `GovernanceActMatchingObserver` with a dispatch-time `GovernanceActDetector` that flows through the advisory pathway, supporting gap detection for implicit governance acts.

**Architecture:** `GovernanceActDetector` (runtime-core POJO) runs `GovernanceActMatchingService.match()` and produces `DispatchAdvisory` with template evidence keys that `LedgerWriteService.record()` already parses. For implicit acts (implicit_commitment, implicit_agreement), it checks `CommitmentStore` for missing commitment records and flags gaps. `MessageService.dispatch()` calls the detector post-persist and merges the advisories into the advisory list before calling `LedgerWriteService.record()`.

**Tech Stack:** Java 21, Quarkus 3.32.2, existing template-registry-api, existing CommitmentStore

## Global Constraints

- Java 21 source, Java 26 JVM
- All commits reference #553
- `casehub.qhorus.governance.matching.enabled` gates the entire pipeline
- Advisory source for detection advisories: `"governance:detect"`
- Evidence keys must match `LedgerWriteService.record()` convention: `template_namespace`, `template_name`, `template_fields`, `template_score`

---

## Batch 1: GovernanceActDetector — detection engine and tests

### Task 1: GovernanceActDetector POJO with CDI-free tests

**Files:**
- Create: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`
- Create: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java`

**Interfaces:**
- Consumes: `GovernanceActMatchingService.match(String, MessageType) → GovernanceActMatch`, `CommitmentReader.findOpenByObligor(String, UUID) → List<Commitment>`
- Produces: `GovernanceActDetector.detect(String content, MessageType type, String sender, UUID channelId) → List<DispatchAdvisory>`

- [ ] **Step 1: Write failing test — matched template produces advisory with evidence**

```java
@Test
void matched_producesAdvisoryWithTemplateEvidence() {
    var registry = new InMemoryTemplateRegistry();
    GovernanceCorpusBootstrap.loadCorpus(registry);
    var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
    var matchingService = new GovernanceActMatchingService(registry, catalogue);
    var commitmentStore = new InMemoryCommitmentStore();
    var detector = new GovernanceActDetector(matchingService, commitmentStore, new ObjectMapper());

    List<DispatchAdvisory> advisories = detector.detect(
            "assigning bug-fix-123 to agent-alpha",
            MessageType.COMMAND, "agent-lead", UUID.randomUUID());

    assertThat(advisories).hasSize(1);
    var advisory = advisories.get(0);
    assertThat(advisory.source()).isEqualTo("governance:detect");
    assertThat(advisory.severity()).isEqualTo(Severity.ADVISORY);
    assertThat(advisory.evidence()).containsEntry("template_namespace", "governance:task");
    assertThat(advisory.evidence()).containsEntry("template_name", "assignment");
    assertThat(advisory.evidence()).containsKey("template_fields");
    assertThat(advisory.evidence()).containsEntry("template_score", 1.0);
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorTest#matched_producesAdvisoryWithTemplateEvidence -pl runtime-core -am -Dsurefire.failIfNoSpecifiedTests=false -f pom.xml`
Expected: compilation error — `GovernanceActDetector` does not exist

- [ ] **Step 3: Implement GovernanceActDetector**

```java
package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.spi.Severity;
import io.casehub.qhorus.api.spi.SuggestedAction;
import io.casehub.qhorus.api.store.CommitmentReader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class GovernanceActDetector {

    private static final String SOURCE = "governance:detect";
    private static final String IMPLICIT_NAMESPACE = "governance:implicit";

    private final GovernanceActMatchingService matchingService;
    private final CommitmentReader commitmentReader;
    private final ObjectMapper objectMapper;

    public GovernanceActDetector(GovernanceActMatchingService matchingService,
                                  CommitmentReader commitmentReader,
                                  ObjectMapper objectMapper) {
        this.matchingService = matchingService;
        this.commitmentReader = commitmentReader;
        this.objectMapper = objectMapper;
    }

    public List<DispatchAdvisory> detect(String content, MessageType type,
                                          String sender, UUID channelId) {
        if (content == null || content.isBlank()) return List.of();

        GovernanceActMatch result = matchingService.match(content, type);
        List<DispatchAdvisory> advisories = new ArrayList<>(2);

        switch (result) {
            case GovernanceActMatch.Matched m -> {
                advisories.add(matchedAdvisory(m));
                if (IMPLICIT_NAMESPACE.equals(m.namespace())) {
                    checkGap(m, sender, channelId, advisories);
                }
            }
            case GovernanceActMatch.NearMiss n -> advisories.add(nearMissAdvisory(n));
            case GovernanceActMatch.Unmatched u -> {}
        }
        return advisories;
    }

    private DispatchAdvisory matchedAdvisory(GovernanceActMatch.Matched m) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("template_namespace", m.namespace());
        evidence.put("template_name", m.templateName());
        try {
            evidence.put("template_fields", objectMapper.writeValueAsString(m.fields()));
        } catch (JsonProcessingException e) {
            evidence.put("template_fields", m.fields().toString());
        }
        evidence.put("template_score", m.score());
        return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                "Governance act detected: " + m.namespace() + ":" + m.templateName(),
                evidence, SuggestedAction.LOG);
    }

    private DispatchAdvisory nearMissAdvisory(GovernanceActMatch.NearMiss n) {
        return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                "Near-miss: message resembles template '" + n.suggestedTemplate()
                        + "' — try: " + n.suggestedFormat(),
                Map.of("suggestedTemplate", n.suggestedTemplate(),
                       "suggestedFormat", n.suggestedFormat()),
                SuggestedAction.LOG);
    }

    private void checkGap(GovernanceActMatch.Matched m, String sender,
                           UUID channelId, List<DispatchAdvisory> advisories) {
        var openCommitments = commitmentReader.findOpenByObligor(sender, channelId);
        if (openCommitments.isEmpty()) {
            advisories.add(new DispatchAdvisory(SOURCE, Severity.ADVISORY,
                    "Implicit governance act without commitment record: "
                            + m.templateName() + " by " + sender,
                    Map.of("gap", "implicit_commitment_without_record",
                           "detectedTemplate", m.templateName(),
                           "sender", sender,
                           "channelId", channelId.toString()),
                    SuggestedAction.INVESTIGATE));
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorTest#matched_producesAdvisoryWithTemplateEvidence -pl runtime-core -am -Dsurefire.failIfNoSpecifiedTests=false -f pom.xml`
Expected: PASS

- [ ] **Step 5: Write remaining CDI-free tests**

Add these tests to `GovernanceActDetectorTest`:

```java
@Test
void nearMiss_producesGuidanceAdvisory() {
    // Use a custom registry with one template that has a NearMiss path
    // The InMemoryTemplateRegistry never produces NearMiss (regex only),
    // so test via mock
    var matchingService = mock(GovernanceActMatchingService.class);
    when(matchingService.match(anyString(), any())).thenReturn(
            new GovernanceActMatch.NearMiss("governance:review", "vote",
                    "I ${decision} this ${subject}"));
    var detector = new GovernanceActDetector(matchingService,
            new InMemoryCommitmentStore(), new ObjectMapper());

    var advisories = detector.detect("I kinda approve this", MessageType.RESPONSE,
            "agent-a", UUID.randomUUID());

    assertThat(advisories).hasSize(1);
    assertThat(advisories.get(0).evidence()).containsEntry("suggestedTemplate", "vote");
    assertThat(advisories.get(0).evidence()).containsEntry("suggestedFormat",
            "I ${decision} this ${subject}");
}

@Test
void unmatched_returnsEmpty() {
    var registry = new InMemoryTemplateRegistry();
    GovernanceCorpusBootstrap.loadCorpus(registry);
    var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
    var matchingService = new GovernanceActMatchingService(registry, catalogue);
    var detector = new GovernanceActDetector(matchingService,
            new InMemoryCommitmentStore(), new ObjectMapper());

    var advisories = detector.detect("The weather is nice today",
            MessageType.COMMAND, "agent-a", UUID.randomUUID());

    assertThat(advisories).isEmpty();
}

@Test
void nullContent_returnsEmpty() {
    var matchingService = mock(GovernanceActMatchingService.class);
    var detector = new GovernanceActDetector(matchingService,
            new InMemoryCommitmentStore(), new ObjectMapper());

    assertThat(detector.detect(null, MessageType.COMMAND, "a", UUID.randomUUID())).isEmpty();
    verify(matchingService, never()).match(anyString(), any());
}

@Test
void implicitCommitment_withoutCommitmentRecord_producesGapAdvisory() {
    var matchingService = mock(GovernanceActMatchingService.class);
    when(matchingService.match(anyString(), any())).thenReturn(
            new GovernanceActMatch.Matched("governance:implicit", "implicit_commitment",
                    Map.of("action", "handle the deployment"), 1.0));
    var commitmentStore = new InMemoryCommitmentStore();
    var detector = new GovernanceActDetector(matchingService, commitmentStore, new ObjectMapper());

    var advisories = detector.detect("I'll handle the deployment",
            MessageType.STATUS, "agent-alpha", UUID.randomUUID());

    assertThat(advisories).hasSize(2); // matched + gap
    assertThat(advisories.get(1).evidence()).containsEntry("gap", "implicit_commitment_without_record");
    assertThat(advisories.get(1).suggestedAction()).isEqualTo(SuggestedAction.INVESTIGATE);
}

@Test
void implicitCommitment_withCommitmentRecord_noGapAdvisory() {
    var channelId = UUID.randomUUID();
    var matchingService = mock(GovernanceActMatchingService.class);
    when(matchingService.match(anyString(), any())).thenReturn(
            new GovernanceActMatch.Matched("governance:implicit", "implicit_commitment",
                    Map.of("action", "handle the deployment"), 1.0));
    var commitmentStore = new InMemoryCommitmentStore();
    // Add an open commitment for the sender in the channel
    commitmentStore.save(new Commitment(UUID.randomUUID(), channelId,
            "corr-1", "agent-alpha", "agent-alpha", null,
            CommitmentState.OPEN, null, null, null, null));
    var detector = new GovernanceActDetector(matchingService, commitmentStore, new ObjectMapper());

    var advisories = detector.detect("I'll handle the deployment",
            MessageType.STATUS, "agent-alpha", channelId);

    assertThat(advisories).hasSize(1); // matched only, no gap
}

@Test
void nonImplicit_noGapCheck() {
    var matchingService = mock(GovernanceActMatchingService.class);
    when(matchingService.match(anyString(), any())).thenReturn(
            new GovernanceActMatch.Matched("governance:task", "assignment",
                    Map.of("task", "bug-fix", "assignee", "alpha"), 1.0));
    var commitmentStore = new InMemoryCommitmentStore();
    var detector = new GovernanceActDetector(matchingService, commitmentStore, new ObjectMapper());

    var advisories = detector.detect("assigning bug-fix to alpha",
            MessageType.COMMAND, "lead", UUID.randomUUID());

    assertThat(advisories).hasSize(1); // matched only, no gap check for non-implicit
}
```

- [ ] **Step 6: Run all detector tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActDetectorTest -pl runtime-core -am -Dsurefire.failIfNoSpecifiedTests=false -f pom.xml`
Expected: all 7 tests PASS

- [ ] **Step 7: Commit**

```bash
git add runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java
git add runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java
git commit -m "feat(#553): GovernanceActDetector POJO with gap detection

Dispatch-time governance act detection engine. Produces DispatchAdvisory
with template evidence keys for LedgerWriteService, and flags implicit
governance acts without matching commitment records.

Refs #553"
```

## Batch 2: Wire into MessageService.dispatch() and remove observer

### Task 2: CdiGovernanceActDetector CDI wrapper

**Files:**
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiGovernanceActDetector.java`

**Interfaces:**
- Consumes: `GovernanceActDetector` (from Task 1), `GovernanceActMatchingService`, `CommitmentReader`, `ObjectMapper`, `QhorusConfig`
- Produces: `CdiGovernanceActDetector` CDI bean (injected by `MessageService`)

- [ ] **Step 1: Create CdiGovernanceActDetector**

```java
package io.casehub.qhorus.runtime.cdi;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.spi.DispatchAdvisory;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.store.CommitmentReader;
import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.qhorus.runtime.governance.GovernanceActDetector;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class CdiGovernanceActDetector {

    private final GovernanceActDetector delegate;
    private final QhorusConfig config;

    @Inject
    public CdiGovernanceActDetector(GovernanceActMatchingService matchingService,
                                     CommitmentReader commitmentReader,
                                     ObjectMapper objectMapper,
                                     QhorusConfig config) {
        this.delegate = new GovernanceActDetector(matchingService, commitmentReader, objectMapper);
        this.config = config;
    }

    CdiGovernanceActDetector() {
        this.delegate = null;
        this.config = null;
    }

    public List<DispatchAdvisory> detect(String content, MessageType type,
                                          String sender, UUID channelId) {
        if (!config.governance().matching().enabled()) return List.of();
        return delegate.detect(content, type, sender, channelId);
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiGovernanceActDetector.java
git commit -m "feat(#553): CdiGovernanceActDetector CDI wrapper

Config-gated CDI wrapper for GovernanceActDetector. Checks
casehub.qhorus.governance.matching.enabled before detection.

Refs #553"
```

### Task 3: Wire into MessageService.dispatch() and delete observer

**Files:**
- Modify: `runtime/src/main/java/io/casehub/qhorus/runtime/message/MessageService.java` — add `CdiGovernanceActDetector` injection, call after persist, merge advisories
- Delete: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserver.java`
- Modify: `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserverTest.java` — rename to `GovernanceActDetectorIntegrationTest`, update assertions for advisory pathway

**Interfaces:**
- Consumes: `CdiGovernanceActDetector.detect()` (from Task 2)
- Produces: advisories merged into `LedgerWriteService.record()` call

- [ ] **Step 1: Add CdiGovernanceActDetector injection to MessageService**

Add field and constructor parameter to `MessageService`:
```java
@Inject CdiGovernanceActDetector governanceActDetector;
```

- [ ] **Step 2: Call detector post-persist, merge advisories before ledger write**

In `MessageService.dispatch()`, after the message is persisted and before `ledgerRecorder.record()` is called, add:

```java
// Governance act detection — post-persist, advisory pathway
List<DispatchAdvisory> governanceAdvisories = governanceActDetector.detect(
        dispatch.content(), dispatch.type(), dispatch.sender(), dispatch.channelId());
if (!governanceAdvisories.isEmpty()) {
    advisories = new ArrayList<>(advisories);
    advisories.addAll(governanceAdvisories);
}
```

The exact insertion point is after `messageStore.put()` and before the `ledgerRecorder.record(channel, message, advisories)` call. Wrap in try-catch to isolate detection failures from dispatch.

- [ ] **Step 3: Delete GovernanceActMatchingObserver**

Use `ide_refactor_safe_delete` on `GovernanceActMatchingObserver.java`. If IntelliJ is unavailable, delete with git:
```bash
git rm runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserver.java
```

- [ ] **Step 4: Update integration test**

Rename `GovernanceActMatchingObserverTest.java` to `GovernanceActDetectorIntegrationTest.java`. The test logic stays the same — dispatch a COMMAND with assignment content, verify ledger entry has template fields populated. The difference is now the template fields come via the advisory pathway rather than the observer's `updateTemplateMatch()`. Add a gap detection integration test:

```java
@Test
void implicitCommitment_withoutCommitmentRecord_producesGapAdvisory() {
    String channelName = "test-gap-" + UUID.randomUUID().toString().substring(0, 8);

    var channel = QuarkusTransaction.requiringNew().call(() ->
            channelService.create(ChannelCreateRequest.builder(channelName).build()));

    var result = QuarkusTransaction.requiringNew().call(() ->
            messageService.dispatch(MessageDispatch.builder()
                    .channelId(channel.id())
                    .sender("agent-tester")
                    .type(MessageType.STATUS)
                    .content("I'll handle the deployment")
                    .actorType(ActorType.AGENT)
                    .build()));

    QuarkusTransaction.requiringNew().run(() -> {
        var entry = ledgerRepo.findByMessageId(result.messageId());
        assertTrue(entry.isPresent(), "Ledger entry must exist");
        var e = entry.get();
        assertEquals("governance:implicit", e.templateNamespace);
        assertEquals("implicit_commitment", e.templateName);
    });
}
```

- [ ] **Step 5: Run full runtime module tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime -f pom.xml`
Expected: all tests PASS (including the renamed integration test)

- [ ] **Step 6: Run full project build**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean test -f pom.xml`
Expected: BUILD SUCCESS

- [ ] **Step 7: Commit**

```bash
git add -A
git commit -m "feat(#553): wire GovernanceActDetector into MessageService.dispatch()

Replace GovernanceActMatchingObserver with dispatch-time detection.
Template matching results flow through the advisory pathway into
LedgerWriteService.record() — single code path, no secondary
updateTemplateMatch() call.

Delete GovernanceActMatchingObserver (replaced by GovernanceActDetector).
Rename integration test to GovernanceActDetectorIntegrationTest.
Add gap detection integration test for implicit commitments.

Refs #553"
```

### Task 4: Update CLAUDE.md

**Files:**
- Modify: `CLAUDE.md`

- [ ] **Step 1: Update CLAUDE.md**

Add documentation for `GovernanceActDetector` in the governance section. Update the `GovernanceActMatchingObserver` reference to note it was replaced. Document the gap detection behavior and advisory pathway.

- [ ] **Step 2: Commit**

```bash
git add CLAUDE.md
git commit -m "docs(#553): document GovernanceActDetector in CLAUDE.md

Refs #553"
```

## References

- [2026-11-30-nlp-detect-dispatch-pipeline-design.md] — design spec
- `runtime/src/main/java/io/casehub/qhorus/runtime/message/MessageService.java` — dispatch pipeline
- `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingService.java` — matching engine
- `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserver.java` — observer being replaced
- `runtime/src/main/java/io/casehub/qhorus/runtime/ledger/LedgerWriteService.java` — advisory template field extraction
- `api/src/main/java/io/casehub/qhorus/api/store/CommitmentReader.java:27` — findOpenByObligor
- `api/src/main/java/io/casehub/qhorus/api/governance/BuiltInGovernanceActs.java:102-117` — implicit templates
- GitHub #553

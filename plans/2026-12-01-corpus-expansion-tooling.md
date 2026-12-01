# Corpus Expansion Tooling Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #557 — feat: corpus expansion tooling — from WARN log to new patterns
**Issue group:** #557

**Goal:** Build a hybrid operator/agent workflow for systematically expanding the governance corpus from unmatched message logs, with fine-grained MCP tools composable by playbooks.

**Architecture:** Fine-grained MCP tools backed by CDI-free POJOs in runtime-core with SPI store. Sentinel marker in GovernanceActDetector for discovery. DB-persisted candidates with hot-load into InMemoryTemplateRegistry on approval. Optional LLM module for pattern generation.

**Tech Stack:** Java 21, Quarkus 3.32.2, platform template-registry-api (CollisionDetector, CorpusQualityHarness, VariationSeeder), H2 for tests

## Global Constraints

- Build: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install`
- Test module: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl <module>`
- Root package: `io.casehub.qhorus`
- Named datasource: `qhorus` — `@PersistenceUnit("qhorus") EntityManager`
- Next migration: V63
- Use `mvn` not `./mvnw`
- After API visibility changes, run `mvn install` from project root
- CDI-free POJOs in `runtime-core/`; CDI wrappers in `runtime/cdi/`
- Store SPI in `api/store/`; JPA impl in `runtime/`; InMemory in `persistence-memory/`
- Contract tests: abstract base in `persistence-memory/src/test/.../contract/`; concrete runner extends it

---

## Batch 1: Foundation — API types + sentinel marker

### Task 1: API types and store SPI

**Files:**
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/CandidateStatus.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/CandidateType.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/CorpusCandidate.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/store/CorpusCandidateStore.java`
- Create: `persistence-memory/src/main/java/io/casehub/qhorus/persistence/memory/InMemoryCorpusCandidateStore.java`
- Test: `persistence-memory/src/test/java/io/casehub/qhorus/persistence/memory/contract/CorpusCandidateStoreContractTest.java`
- Test: `persistence-memory/src/test/java/io/casehub/qhorus/persistence/memory/InMemoryCorpusCandidateStoreTest.java`

**Interfaces:**
- Consumes: `MessageType` (from `api/message/`)
- Produces: `CandidateStatus`, `CandidateType`, `CorpusCandidate`, `CorpusCandidateStore` — used by all subsequent tasks

- [ ] **Step 1: Write CandidateStatus enum**

```java
package io.casehub.qhorus.api.governance;

public enum CandidateStatus {
    STAGED, APPROVED, REJECTED, DEACTIVATED;

    public boolean isTerminal() {
        return this == REJECTED || this == DEACTIVATED;
    }

    public boolean isActive() {
        return this == APPROVED;
    }
}
```

- [ ] **Step 2: Write CandidateType enum**

```java
package io.casehub.qhorus.api.governance;

public enum CandidateType {
    PATTERN, TEMPLATE, NAMESPACE
}
```

- [ ] **Step 3: Write CorpusCandidate record**

```java
package io.casehub.qhorus.api.governance;

import io.casehub.qhorus.api.message.MessageType;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record CorpusCandidate(
    UUID id,
    String namespace,
    String templateName,
    String pattern,
    CandidateType candidateType,
    CandidateStatus status,
    String variables,
    List<MessageType> applicableTypes,
    Long sourceMessageId,
    String createdBy,
    String reviewedBy,
    String rejectionReason,
    String tenancyId,
    Instant createdAt,
    Instant reviewedAt
) {
    public CorpusCandidate {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(templateName, "templateName");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(candidateType, "candidateType");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdBy, "createdBy");
        applicableTypes = applicableTypes != null ? List.copyOf(applicableTypes) : List.of();
    }
}
```

- [ ] **Step 4: Write CorpusCandidateStore interface**

```java
package io.casehub.qhorus.api.store;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CorpusCandidate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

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

- [ ] **Step 5: Write InMemoryCorpusCandidateStore**

```java
package io.casehub.qhorus.persistence.memory;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Alternative
@Priority(1)
@ApplicationScoped
public class InMemoryCorpusCandidateStore implements CorpusCandidateStore {

    private final Map<UUID, CorpusCandidate> store = new ConcurrentHashMap<>();

    @Override
    public CorpusCandidate put(CorpusCandidate candidate) {
        UUID id = candidate.id() != null ? candidate.id() : UUID.randomUUID();
        Instant now = Instant.now();
        CorpusCandidate stored = new CorpusCandidate(
                id, candidate.namespace(), candidate.templateName(), candidate.pattern(),
                candidate.candidateType(), candidate.status(), candidate.variables(),
                candidate.applicableTypes(), candidate.sourceMessageId(),
                candidate.createdBy(), candidate.reviewedBy(), candidate.rejectionReason(),
                candidate.tenancyId(), candidate.createdAt() != null ? candidate.createdAt() : now,
                candidate.reviewedAt());
        store.put(id, stored);
        return stored;
    }

    @Override
    public Optional<CorpusCandidate> find(UUID id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public List<CorpusCandidate> findByStatus(CandidateStatus status) {
        return store.values().stream().filter(c -> c.status() == status).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespace(String namespace) {
        return store.values().stream().filter(c -> c.namespace().equals(namespace)).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespaceAndStatus(String namespace, CandidateStatus status) {
        return store.values().stream()
                .filter(c -> c.namespace().equals(namespace) && c.status() == status)
                .toList();
    }

    @Override
    public List<CorpusCandidate> findApproved() {
        return findByStatus(CandidateStatus.APPROVED);
    }

    @Override
    public void delete(UUID id) {
        store.remove(id);
    }

    public void clear() {
        store.clear();
    }
}
```

- [ ] **Step 6: Write CorpusCandidateStoreContractTest (abstract)**

```java
package io.casehub.qhorus.persistence.memory.contract;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public abstract class CorpusCandidateStoreContractTest {

    protected abstract CorpusCandidate put(CorpusCandidate candidate);
    protected abstract Optional<CorpusCandidate> find(UUID id);
    protected abstract List<CorpusCandidate> findByStatus(CandidateStatus status);
    protected abstract List<CorpusCandidate> findByNamespace(String namespace);
    protected abstract List<CorpusCandidate> findByNamespaceAndStatus(String namespace, CandidateStatus status);
    protected abstract List<CorpusCandidate> findApproved();
    protected abstract void delete(UUID id);
    protected abstract void reset();

    @BeforeEach
    void beforeEach() {
        reset();
    }

    static CorpusCandidate candidate(String namespace, String templateName,
                                      CandidateStatus status, CandidateType type) {
        return new CorpusCandidate(null, namespace, templateName,
                "${assignee} handles ${task}", type, status, null, List.of(),
                null, "test-actor", null, null, "default", null, null);
    }

    @Test
    void put_assignsId_whenNull() {
        CorpusCandidate result = put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(result.id()).isNotNull();
    }

    @Test
    void find_returnsCandidate_whenExists() {
        CorpusCandidate stored = put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(find(stored.id())).isPresent();
    }

    @Test
    void find_returnsEmpty_whenAbsent() {
        assertThat(find(UUID.randomUUID())).isEmpty();
    }

    @Test
    void findByStatus_filtersCorrectly() {
        put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        put(candidate("governance:task", "delegation", CandidateStatus.APPROVED, CandidateType.PATTERN));
        assertThat(findByStatus(CandidateStatus.STAGED)).hasSize(1);
        assertThat(findByStatus(CandidateStatus.APPROVED)).hasSize(1);
        assertThat(findByStatus(CandidateStatus.REJECTED)).isEmpty();
    }

    @Test
    void findByNamespace_filtersCorrectly() {
        put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        put(candidate("governance:review", "vote", CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(findByNamespace("governance:task")).hasSize(1);
        assertThat(findByNamespace("governance:review")).hasSize(1);
        assertThat(findByNamespace("governance:other")).isEmpty();
    }

    @Test
    void findByNamespaceAndStatus_combinesFilters() {
        put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        put(candidate("governance:task", "delegation", CandidateStatus.APPROVED, CandidateType.PATTERN));
        put(candidate("governance:review", "vote", CandidateStatus.STAGED, CandidateType.PATTERN));
        assertThat(findByNamespaceAndStatus("governance:task", CandidateStatus.STAGED)).hasSize(1);
        assertThat(findByNamespaceAndStatus("governance:task", CandidateStatus.APPROVED)).hasSize(1);
        assertThat(findByNamespaceAndStatus("governance:review", CandidateStatus.APPROVED)).isEmpty();
    }

    @Test
    void findApproved_returnsOnlyApproved() {
        put(candidate("governance:task", "assignment", CandidateStatus.STAGED, CandidateType.PATTERN));
        put(candidate("governance:task", "delegation", CandidateStatus.APPROVED, CandidateType.PATTERN));
        assertThat(findApproved()).hasSize(1);
        assertThat(findApproved().get(0).status()).isEqualTo(CandidateStatus.APPROVED);
    }

    @Test
    void delete_removesCandidate() {
        CorpusCandidate stored = put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        delete(stored.id());
        assertThat(find(stored.id())).isEmpty();
    }

    @Test
    void put_updatesExistingCandidate() {
        CorpusCandidate stored = put(candidate("governance:task", "assignment",
                CandidateStatus.STAGED, CandidateType.PATTERN));
        CorpusCandidate updated = new CorpusCandidate(stored.id(), stored.namespace(),
                stored.templateName(), stored.pattern(), stored.candidateType(),
                CandidateStatus.APPROVED, stored.variables(), stored.applicableTypes(),
                stored.sourceMessageId(), stored.createdBy(), "reviewer",
                null, stored.tenancyId(), stored.createdAt(), java.time.Instant.now());
        put(updated);
        assertThat(find(stored.id()).get().status()).isEqualTo(CandidateStatus.APPROVED);
    }
}
```

- [ ] **Step 7: Write InMemoryCorpusCandidateStoreTest (concrete runner)**

```java
package io.casehub.qhorus.persistence.memory;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.persistence.memory.contract.CorpusCandidateStoreContractTest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

class InMemoryCorpusCandidateStoreTest extends CorpusCandidateStoreContractTest {

    private final InMemoryCorpusCandidateStore store = new InMemoryCorpusCandidateStore();

    @Override protected CorpusCandidate put(CorpusCandidate c) { return store.put(c); }
    @Override protected Optional<CorpusCandidate> find(UUID id) { return store.find(id); }
    @Override protected List<CorpusCandidate> findByStatus(CandidateStatus s) { return store.findByStatus(s); }
    @Override protected List<CorpusCandidate> findByNamespace(String ns) { return store.findByNamespace(ns); }
    @Override protected List<CorpusCandidate> findByNamespaceAndStatus(String ns, CandidateStatus s) {
        return store.findByNamespaceAndStatus(ns, s);
    }
    @Override protected List<CorpusCandidate> findApproved() { return store.findApproved(); }
    @Override protected void delete(UUID id) { store.delete(id); }
    @Override protected void reset() { store.clear(); }
}
```

- [ ] **Step 8: Run tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl persistence-memory -Dtest=InMemoryCorpusCandidateStoreTest`
Expected: all 8 contract tests PASS

- [ ] **Step 9: Run `mvn install` from project root (API visibility change)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn install -DskipTests`

- [ ] **Step 10: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/CandidateStatus.java \
        api/src/main/java/io/casehub/qhorus/api/governance/CandidateType.java \
        api/src/main/java/io/casehub/qhorus/api/governance/CorpusCandidate.java \
        api/src/main/java/io/casehub/qhorus/api/store/CorpusCandidateStore.java \
        persistence-memory/src/main/java/io/casehub/qhorus/persistence/memory/InMemoryCorpusCandidateStore.java \
        persistence-memory/src/test/java/io/casehub/qhorus/persistence/memory/contract/CorpusCandidateStoreContractTest.java \
        persistence-memory/src/test/java/io/casehub/qhorus/persistence/memory/InMemoryCorpusCandidateStoreTest.java
git commit -m "feat(#557): add CorpusCandidate domain types and store SPI with InMemory impl Refs #557"
```

---

### Task 2: Sentinel marker for unmatched messages

**Files:**
- Modify: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/UnmatchedMessage.java`
- Modify: `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceMatchReader.java`
- Modify: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/JpaGovernanceMatchReader.java`
- Modify: `persistence-memory/src/main/java/io/casehub/qhorus/persistence/memory/InMemoryGovernanceMatchReader.java`
- Test: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java`

**Interfaces:**
- Consumes: `GovernanceActMatch.Unmatched`, `DispatchAdvisory`, `GovernanceMatchReader`
- Produces: `UnmatchedMessage` record, `GovernanceMatchReader.findUnmatchedMessages()` — used by Task 3

- [ ] **Step 1: Write failing test for sentinel marker in GovernanceActDetectorTest**

Add to existing `GovernanceActDetectorTest.java`:

```java
@Test
void unmatched_producesSentinelAdvisory() {
    var detector = detectorWithCorpus();

    var advisories = detector.detect(
            "this is completely unrelated to governance",
            MessageType.COMMAND, "agent-x", UUID.randomUUID());

    assertThat(advisories).hasSize(1);
    var advisory = advisories.get(0);
    assertThat(advisory.source()).isEqualTo("governance:detect");
    assertThat(advisory.severity()).isEqualTo(Severity.ADVISORY);
    assertThat(advisory.evidence()).containsEntry("template_namespace", "governance:unmatched");
    assertThat(advisory.evidence()).containsEntry("template_name", "unmatched");
    assertThat(advisory.evidence()).containsEntry("template_score", 0.0);
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=GovernanceActDetectorTest#unmatched_producesSentinelAdvisory`
Expected: FAIL — the `Unmatched` case currently has an empty block `case GovernanceActMatch.Unmatched u -> {}`

- [ ] **Step 3: Implement sentinel marker in GovernanceActDetector**

In `GovernanceActDetector.java`, add the constant and method:

```java
private static final String UNMATCHED_NAMESPACE = "governance:unmatched";
```

Add the `unmatchedAdvisory` method:

```java
private DispatchAdvisory unmatchedAdvisory(String content) {
    return new DispatchAdvisory(SOURCE, Severity.ADVISORY,
            "No governance act template matched",
            Map.of("template_namespace", UNMATCHED_NAMESPACE,
                   "template_name", "unmatched",
                   "template_score", 0.0),
            SuggestedAction.LOG);
}
```

Replace the empty `Unmatched` branch in `detect()`:

```java
// Before:
case GovernanceActMatch.Unmatched u -> {}

// After:
case GovernanceActMatch.Unmatched u -> advisories.add(unmatchedAdvisory(content));
```

- [ ] **Step 4: Run test to verify it passes**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=GovernanceActDetectorTest#unmatched_producesSentinelAdvisory`
Expected: PASS

- [ ] **Step 5: Run all existing detector tests to check for regressions**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=GovernanceActDetectorTest`
Expected: all tests PASS. Existing tests send content that matches templates, so they won't produce unmatched advisories.

- [ ] **Step 6: Write UnmatchedMessage record**

```java
package io.casehub.qhorus.api.governance;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record UnmatchedMessage(
    Long entryId,
    String content,
    String messageType,
    UUID channelId,
    String sender,
    Instant occurredAt,
    int occurrenceCount
) {
    public UnmatchedMessage {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(messageType, "messageType");
    }
}
```

- [ ] **Step 7: Add `findUnmatchedMessages()` to GovernanceMatchReader interface**

```java
default List<UnmatchedMessage> findUnmatchedMessages(UUID channelId, Long afterEntryId,
                                                      int limit, String tenancyId) {
    return List.of();
}
```

Add this as a default method to `GovernanceMatchReader` so existing implementations don't break.

- [ ] **Step 8: Implement in JpaGovernanceMatchReader**

```java
@Override
public List<UnmatchedMessage> findUnmatchedMessages(UUID channelId, Long afterEntryId,
                                                     int limit, String tenancyId) {
    String jpql = "SELECT e FROM MessageLedgerEntry e WHERE e.templateNamespace = 'governance:unmatched'"
                + " AND e.tenancyId = ?1";
    int paramIdx = 2;
    if (channelId != null) {
        jpql += " AND e.channelId = ?" + paramIdx++;
    }
    if (afterEntryId != null) {
        jpql += " AND e.id > ?" + paramIdx++;
    }
    jpql += " ORDER BY e.id DESC";

    var query = ledgerRepo.getEntityManager().createQuery(jpql, ledgerRepo.getEntityClass());
    query.setParameter(1, tenancyId != null ? tenancyId : "default");
    paramIdx = 2;
    if (channelId != null) query.setParameter(paramIdx++, channelId);
    if (afterEntryId != null) query.setParameter(paramIdx++, afterEntryId);
    query.setMaxResults(limit);

    return query.getResultList().stream()
            .map(e -> new UnmatchedMessage(e.id, e.content, e.messageType,
                    e.channelId, e.actorId, e.occurredAt, 1))
            .toList();
}
```

Note: Content deduplication and occurrence counting happen in `CorpusExpansionService` (Task 3), not at the JPA layer. The JPA query returns raw entries.

- [ ] **Step 9: Implement in InMemoryGovernanceMatchReader**

Add to `InMemoryGovernanceMatchReader.java`:

```java
@Override
public List<UnmatchedMessage> findUnmatchedMessages(UUID channelId, Long afterEntryId,
                                                     int limit, String tenancyId) {
    return List.of();
}
```

- [ ] **Step 10: Run `mvn install` from project root (API change)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn install -DskipTests`

- [ ] **Step 11: Commit**

```bash
git add runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActDetector.java \
        api/src/main/java/io/casehub/qhorus/api/governance/UnmatchedMessage.java \
        api/src/main/java/io/casehub/qhorus/api/governance/GovernanceMatchReader.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/governance/JpaGovernanceMatchReader.java \
        persistence-memory/src/main/java/io/casehub/qhorus/persistence/memory/InMemoryGovernanceMatchReader.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActDetectorTest.java
git commit -m "feat(#557): sentinel marker for unmatched messages in GovernanceActDetector Refs #557"
```

---

## Batch 2: Core services — CDI-free POJOs

### Task 3: CorpusExpansionService + CorpusCandidateValidator

**Files:**
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/TemplateSuggestion.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/ValidationReport.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/CandidateValidation.java`
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/CollisionDetail.java`
- Create: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/CorpusExpansionService.java`
- Create: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/CorpusCandidateValidator.java`
- Test: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/CorpusExpansionServiceTest.java`
- Test: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/CorpusCandidateValidatorTest.java`

**Interfaces:**
- Consumes: `GovernanceMatchReader.findUnmatchedMessages()` (Task 2), `CorpusCandidateStore` (Task 1), `GovernanceActMatchingService`, `CollisionDetector`, `CorpusQualityHarness`, `PatternDiscriminator`
- Produces: `CorpusExpansionService.listUnmatched()`, `suggestTemplate()`, `stageCandidate()`, `CorpusCandidateValidator.validate()`, `validateBatch()` — used by Task 4 and Task 6

- [ ] **Step 1: Write API records**

`TemplateSuggestion.java`:
```java
package io.casehub.qhorus.api.governance;

public record TemplateSuggestion(
    String outcome,
    String namespace,
    String templateName,
    String suggestedFormat,
    double score
) {
    public static TemplateSuggestion matched(String namespace, String templateName, double score) {
        return new TemplateSuggestion("matched", namespace, templateName, null, score);
    }

    public static TemplateSuggestion nearMiss(String namespace, String templateName, String format) {
        return new TemplateSuggestion("near_miss", namespace, templateName, format, 0.0);
    }

    public static TemplateSuggestion newTemplate(String namespace, String templateName) {
        return new TemplateSuggestion("new_template", namespace, templateName, null, 0.0);
    }
}
```

`CandidateValidation.java`:
```java
package io.casehub.qhorus.api.governance;

import java.util.UUID;

public record CandidateValidation(UUID candidateId, String pattern, boolean passed, String failureReason) {}
```

`CollisionDetail.java`:
```java
package io.casehub.qhorus.api.governance;

public record CollisionDetail(String variation, String collidingNamespace, String collidingTemplate) {}
```

`ValidationReport.java`:
```java
package io.casehub.qhorus.api.governance;

import java.util.List;

public record ValidationReport(
    String namespace,
    List<CandidateValidation> candidates,
    int passCount,
    int failCount,
    List<CollisionDetail> collisions
) {}
```

- [ ] **Step 2: Write failing tests for CorpusExpansionService**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.TemplateSuggestion;
import io.casehub.qhorus.api.governance.UnmatchedMessage;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.persistence.memory.InMemoryCorpusCandidateStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CorpusExpansionServiceTest {

    private io.casehub.qhorus.api.governance.GovernanceMatchReader matchReader;
    private InMemoryCorpusCandidateStore candidateStore;
    private GovernanceActMatchingService matchingService;
    private CorpusExpansionService service;

    @BeforeEach
    void setUp() {
        matchReader = mock(io.casehub.qhorus.api.governance.GovernanceMatchReader.class);
        candidateStore = new InMemoryCorpusCandidateStore();
        matchingService = mock(GovernanceActMatchingService.class);
        service = new CorpusExpansionService(matchReader, candidateStore, matchingService);
    }

    @Test
    void listUnmatched_deduplicatesByNormalisedContent() {
        when(matchReader.findUnmatchedMessages(any(), any(), anyInt(), anyString()))
                .thenReturn(List.of(
                        new UnmatchedMessage(1L, "Hello World", "COMMAND", UUID.randomUUID(), "agent-a", Instant.now(), 1),
                        new UnmatchedMessage(2L, "hello  world", "COMMAND", UUID.randomUUID(), "agent-b", Instant.now(), 1),
                        new UnmatchedMessage(3L, "different message", "COMMAND", UUID.randomUUID(), "agent-c", Instant.now(), 1)));

        var results = service.listUnmatched(null, null, 100, "default");

        assertThat(results).hasSize(2);
        var helloResult = results.stream().filter(r -> r.content().equalsIgnoreCase("hello world")).findFirst().orElseThrow();
        assertThat(helloResult.occurrenceCount()).isEqualTo(2);
    }

    @Test
    void suggestTemplate_returnsMatched_whenContentMatchesExistingTemplate() {
        when(matchingService.match(anyString(), any(MessageType.class)))
                .thenReturn(new GovernanceActMatch.Matched("governance:task", "assignment",
                        java.util.Map.of("task", "bug-fix"), 1.0));

        var result = service.suggestTemplate("assigning bug-fix to agent-alpha", MessageType.COMMAND);

        assertThat(result.outcome()).isEqualTo("matched");
        assertThat(result.namespace()).isEqualTo("governance:task");
        assertThat(result.templateName()).isEqualTo("assignment");
    }

    @Test
    void suggestTemplate_returnsNewTemplate_whenUnmatched() {
        when(matchingService.match(anyString(), any(MessageType.class)))
                .thenReturn(new GovernanceActMatch.Unmatched());
        when(matchingService.resolveNamespaces(any(MessageType.class)))
                .thenReturn(Set.of("governance:task", "governance:review"));

        var result = service.suggestTemplate("something entirely new", MessageType.COMMAND);

        assertThat(result.outcome()).isEqualTo("new_template");
        assertThat(result.namespace()).isNotBlank();
    }

    @Test
    void stageCandidate_persistsWithStagedStatus() {
        CorpusCandidate staged = service.stageCandidate("governance:task", "assignment",
                "${agent} takes ${task}", CandidateType.PATTERN, null, List.of(), null, "agent-a", "default");

        assertThat(staged.status()).isEqualTo(CandidateStatus.STAGED);
        assertThat(staged.id()).isNotNull();
        assertThat(candidateStore.find(staged.id())).isPresent();
    }
}
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=CorpusExpansionServiceTest`
Expected: FAIL — class `CorpusExpansionService` does not exist

- [ ] **Step 4: Implement CorpusExpansionService**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.api.governance.TemplateSuggestion;
import io.casehub.qhorus.api.governance.UnmatchedMessage;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.store.CorpusCandidateStore;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

public class CorpusExpansionService {

    private final GovernanceMatchReader matchReader;
    private final CorpusCandidateStore candidateStore;
    private final GovernanceActMatchingService matchingService;

    public CorpusExpansionService(GovernanceMatchReader matchReader,
                                  CorpusCandidateStore candidateStore,
                                  GovernanceActMatchingService matchingService) {
        this.matchReader = matchReader;
        this.candidateStore = candidateStore;
        this.matchingService = matchingService;
    }

    public List<UnmatchedMessage> listUnmatched(UUID channelId, Long afterEntryId,
                                                 int limit, String tenancyId) {
        List<UnmatchedMessage> raw = matchReader.findUnmatchedMessages(channelId, afterEntryId, limit, tenancyId);
        Map<String, UnmatchedMessage> deduped = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();

        for (UnmatchedMessage msg : raw) {
            String normalised = normalise(msg.content());
            counts.merge(normalised, 1, Integer::sum);
            deduped.putIfAbsent(normalised, msg);
        }

        List<UnmatchedMessage> results = new ArrayList<>();
        for (var entry : deduped.entrySet()) {
            UnmatchedMessage original = entry.getValue();
            int count = counts.get(entry.getKey());
            results.add(new UnmatchedMessage(original.entryId(), original.content(),
                    original.messageType(), original.channelId(), original.sender(),
                    original.occurredAt(), count));
        }

        results.sort((a, b) -> Integer.compare(b.occurrenceCount(), a.occurrenceCount()));
        return results;
    }

    public TemplateSuggestion suggestTemplate(String content, MessageType messageType) {
        GovernanceActMatch result = matchingService.match(content, messageType);
        return switch (result) {
            case GovernanceActMatch.Matched m ->
                    TemplateSuggestion.matched(m.namespace(), m.templateName(), m.score());
            case GovernanceActMatch.NearMiss n ->
                    TemplateSuggestion.nearMiss(n.namespace(), n.suggestedTemplate(), n.suggestedFormat());
            case GovernanceActMatch.Unmatched u -> {
                Set<String> namespaces = new TreeSet<>(matchingService.resolveNamespaces(messageType));
                String namespace = namespaces.isEmpty() ? "governance:uncategorised" : namespaces.iterator().next();
                String templateName = deriveTemplateName(content);
                yield TemplateSuggestion.newTemplate(namespace, templateName);
            }
        };
    }

    public CorpusCandidate stageCandidate(String namespace, String templateName, String pattern,
                                           CandidateType candidateType, String variables,
                                           List<MessageType> applicableTypes,
                                           Long sourceMessageId, String createdBy, String tenancyId) {
        return candidateStore.put(new CorpusCandidate(null, namespace, templateName, pattern,
                candidateType, CandidateStatus.STAGED, variables, applicableTypes,
                sourceMessageId, createdBy, null, null, tenancyId, null, null));
    }

    private static String normalise(String content) {
        return content.toLowerCase().replaceAll("\\s+", " ").trim();
    }

    private static String deriveTemplateName(String content) {
        String[] words = content.toLowerCase().replaceAll("[^a-z0-9\\s]", "").trim().split("\\s+");
        if (words.length == 0) return "unknown";
        if (words.length <= 3) return String.join("_", words);
        return words[0] + "_" + words[1] + "_" + words[2];
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=CorpusExpansionServiceTest`
Expected: PASS

- [ ] **Step 6: Write failing tests for CorpusCandidateValidator**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CandidateValidation;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.template.registry.CollisionDetector;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CorpusCandidateValidatorTest {

    private InMemoryTemplateRegistry registry;
    private CorpusCandidateValidator validator;

    @BeforeEach
    void setUp() {
        registry = new InMemoryTemplateRegistry();
        InputStream is = getClass().getClassLoader()
                .getResourceAsStream("corpus/governance/task.corpus.yaml");
        registry.register(CorpusLoader.loadNamespace(is));
        validator = new CorpusCandidateValidator(0.8);
    }

    @Test
    void validate_passes_forValidPattern() {
        CorpusCandidate candidate = candidate("governance:task", "assignment",
                "${assignee}, please take on ${task} immediately",
                CandidateType.PATTERN, null);

        CandidateValidation result = validator.validate(candidate, registry);

        assertThat(result.passed()).isTrue();
    }

    @Test
    void validate_fails_forWeakPattern() {
        CorpusCandidate candidate = candidate("governance:task", "assignment",
                "${assignee} ${task}",
                CandidateType.PATTERN, null);

        CandidateValidation result = validator.validate(candidate, registry);

        assertThat(result.passed()).isFalse();
        assertThat(result.failureReason()).contains("literal anchor");
    }

    @Test
    void validate_fails_forCollidingPattern() {
        CorpusCandidate candidate = candidate("governance:task", "new_template",
                "assigning ${task} to ${assignee}",
                CandidateType.TEMPLATE,
                "{\"task\": {\"type\": \"string\"}, \"assignee\": {\"type\": \"string\"}}");

        CandidateValidation result = validator.validate(candidate, registry);

        assertThat(result.passed()).isFalse();
        assertThat(result.failureReason()).contains("collision");
    }

    @Test
    void validateBatch_returnsPerCandidateResults() {
        List<CorpusCandidate> candidates = List.of(
                candidate("governance:task", "assignment",
                        "${assignee}, urgently handle ${task}", CandidateType.PATTERN, null),
                candidate("governance:task", "assignment",
                        "${assignee} ${task}", CandidateType.PATTERN, null));

        var results = validator.validateBatch(candidates, registry);

        assertThat(results).hasSize(2);
        assertThat(results.get(0).passed()).isTrue();
        assertThat(results.get(1).passed()).isFalse();
    }

    static CorpusCandidate candidate(String namespace, String templateName,
                                      String pattern, CandidateType type, String variables) {
        return new CorpusCandidate(java.util.UUID.randomUUID(), namespace, templateName,
                pattern, type, CandidateStatus.STAGED, variables, List.of(),
                null, "test-actor", null, null, "default", null, null);
    }
}
```

- [ ] **Step 7: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=CorpusCandidateValidatorTest`
Expected: FAIL — class does not exist

- [ ] **Step 8: Implement CorpusCandidateValidator**

```java
package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.governance.CandidateValidation;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.template.registry.CollisionDetector;
import io.casehub.template.registry.CorpusQualityHarness;
import io.casehub.template.registry.CorpusQualityReport;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateNamespace;
import io.casehub.template.registry.TemplateSchema;
import io.casehub.template.registry.UnifiedTemplateRegistry;
import io.casehub.template.registry.VariationFixture;
import io.casehub.yaml.core.resolver.VariableConstraint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class CorpusCandidateValidator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final double qualityThreshold;

    public CorpusCandidateValidator(double qualityThreshold) {
        this.qualityThreshold = qualityThreshold;
    }

    public CandidateValidation validate(CorpusCandidate candidate, UnifiedTemplateRegistry registry) {
        if (!PatternDiscriminator.hasLiteralAnchor(candidate.pattern())) {
            return new CandidateValidation(candidate.id(), candidate.pattern(), false,
                    "Pattern has no literal anchor — after removing ${variable} references, " +
                    "at least one alphabetic word of 2+ characters is required.");
        }

        Map<String, VariableConstraint> parsedVars = parseVariables(candidate.variables());

        List<CollisionDetector.Collision> collisions = CollisionDetector.detect(
                List.of(candidate.pattern()), parsedVars,
                candidate.namespace(), candidate.templateName(), registry);
        if (!collisions.isEmpty()) {
            CollisionDetector.Collision c = collisions.get(0);
            return new CandidateValidation(candidate.id(), candidate.pattern(), false,
                    "Pattern collision with " + c.collidingNamespace() + ":" + c.collidingTemplate());
        }

        InMemoryTemplateRegistry tempRegistry = buildTempRegistry(candidate, registry);
        String testInput = substituteTestValues(candidate.pattern(), parsedVars);
        VariationFixture fixture = new VariationFixture(candidate.templateName(), testInput, true, Map.of());
        CorpusQualityHarness harness = new CorpusQualityHarness(tempRegistry);
        CorpusQualityReport report = harness.evaluate(candidate.namespace(), List.of(fixture));

        if (report.matchRate() < qualityThreshold) {
            return new CandidateValidation(candidate.id(), candidate.pattern(), false,
                    "Quality check failed: match rate " + String.format("%.1f%%", report.matchRate() * 100)
                    + " below threshold " + String.format("%.1f%%", qualityThreshold * 100));
        }

        return new CandidateValidation(candidate.id(), candidate.pattern(), true, null);
    }

    public List<CandidateValidation> validateBatch(List<CorpusCandidate> candidates,
                                                     UnifiedTemplateRegistry registry) {
        List<CandidateValidation> results = new ArrayList<>();
        for (CorpusCandidate candidate : candidates) {
            results.add(validate(candidate, registry));
        }
        return results;
    }

    InMemoryTemplateRegistry buildTempRegistry(CorpusCandidate candidate,
                                                         UnifiedTemplateRegistry registry) {
        InMemoryTemplateRegistry temp = new InMemoryTemplateRegistry();
        for (String ns : registry.namespaces()) {
            List<TemplateSchema> schemas = registry.schemas(ns);
            Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
            for (TemplateSchema schema : schemas) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                if (ns.equals(candidate.namespace()) && schema.name().equals(candidate.templateName())) {
                    patterns.add(candidate.pattern());
                }
                defs.put(schema.name(), new TemplateDefinition(schema.name(), patterns,
                        schema.variables(), null));
            }
            if (ns.equals(candidate.namespace()) && !defs.containsKey(candidate.templateName())) {
                Map<String, VariableConstraint> vars = parseVariables(candidate.variables());
                defs.put(candidate.templateName(), new TemplateDefinition(
                        candidate.templateName(), List.of(candidate.pattern()), vars, null));
            }
            temp.register(new TemplateNamespace(ns, defs, "en"));
        }
        if (!registry.namespaces().contains(candidate.namespace())) {
            Map<String, VariableConstraint> vars = parseVariables(candidate.variables());
            Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
            defs.put(candidate.templateName(), new TemplateDefinition(
                    candidate.templateName(), List.of(candidate.pattern()), vars, null));
            temp.register(new TemplateNamespace(candidate.namespace(), defs, "en"));
        }
        return temp;
    }

    static Map<String, VariableConstraint> parseVariables(String variablesJson) {
        if (variablesJson == null || variablesJson.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode root = MAPPER.readTree(variablesJson);
            Map<String, VariableConstraint> result = new LinkedHashMap<>();
            var fields = root.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String type = "string";
                boolean required = true;
                JsonNode typeNode = entry.getValue().get("type");
                if (typeNode != null) type = typeNode.asText();
                JsonNode reqNode = entry.getValue().get("required");
                if (reqNode != null) required = reqNode.asBoolean();
                VariableConstraint constraint;
                if ("enum".equals(type)) {
                    JsonNode valuesNode = entry.getValue().get("values");
                    List<String> values = new ArrayList<>();
                    if (valuesNode != null && valuesNode.isArray()) {
                        for (JsonNode v : valuesNode) values.add(v.asText());
                    }
                    constraint = VariableConstraint.enumOf(values.toArray(new String[0]));
                } else {
                    constraint = VariableConstraint.string();
                }
                result.put(entry.getKey(), required ? constraint : constraint.optional());
            }
            return result;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String substituteTestValues(String pattern, Map<String, VariableConstraint> variables) {
        String result = pattern;
        for (var entry : variables.entrySet()) {
            String placeholder = "${" + entry.getKey() + "}";
            if (!result.contains(placeholder)) continue;
            String testValue;
            if (entry.getValue() instanceof VariableConstraint.EnumConstraint ec) {
                testValue = ec.values().iterator().next();
            } else {
                testValue = "__test_" + entry.getKey() + "__";
            }
            result = result.replace(placeholder, testValue);
        }
        return result;
    }
}
```

- [ ] **Step 9: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=CorpusCandidateValidatorTest`
Expected: PASS

- [ ] **Step 10: Run `mvn install` from project root (API change)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn install -DskipTests`

- [ ] **Step 11: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/TemplateSuggestion.java \
        api/src/main/java/io/casehub/qhorus/api/governance/ValidationReport.java \
        api/src/main/java/io/casehub/qhorus/api/governance/CandidateValidation.java \
        api/src/main/java/io/casehub/qhorus/api/governance/CollisionDetail.java \
        runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/CorpusExpansionService.java \
        runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/CorpusCandidateValidator.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/CorpusExpansionServiceTest.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/CorpusCandidateValidatorTest.java
git commit -m "feat(#557): CorpusExpansionService and CorpusCandidateValidator Refs #557"
```

---

### Task 4: CorpusApprovalService

**Files:**
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/ApprovalResult.java`
- Create: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/CorpusApprovalService.java`
- Test: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/CorpusApprovalServiceTest.java`

**Interfaces:**
- Consumes: `CorpusCandidateValidator.validate()` (Task 3), `CorpusCandidateStore` (Task 1), `InMemoryTemplateRegistry`, `GovernanceActCatalogue`, `MessageDispatcher`
- Produces: `CorpusApprovalService.approve()`, `approveValidated()`, `deactivate()`, `reject()` — used by Task 6

- [ ] **Step 1: Write ApprovalResult record**

```java
package io.casehub.qhorus.api.governance;

import java.util.List;
import java.util.UUID;

public record ApprovalResult(
    int approvedCount,
    int skippedCount,
    List<UUID> approvedIds,
    List<CandidateValidation> failures
) {}
```

- [ ] **Step 2: Write failing tests for CorpusApprovalService**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageDispatcher;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.persistence.memory.InMemoryCorpusCandidateStore;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class CorpusApprovalServiceTest {

    private InMemoryCorpusCandidateStore candidateStore;
    private InMemoryTemplateRegistry registry;
    private GovernanceActCatalogue catalogue;
    private CorpusCandidateValidator validator;
    private CorpusApprovalService service;

    @BeforeEach
    void setUp() {
        candidateStore = new InMemoryCorpusCandidateStore();
        registry = new InMemoryTemplateRegistry();
        InputStream is = getClass().getClassLoader()
                .getResourceAsStream("corpus/governance/task.corpus.yaml");
        registry.register(CorpusLoader.loadNamespace(is));
        catalogue = new DefaultGovernanceActCatalogue(
                io.casehub.qhorus.api.governance.BuiltInGovernanceActs.ALL);
        validator = new CorpusCandidateValidator(0.8);
        MessageDispatcher dispatcher = mock(MessageDispatcher.class);
        service = new CorpusApprovalService(candidateStore, validator, registry,
                catalogue, dispatcher);
    }

    @Test
    void approve_movesToApproved_andHotLoads() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));

        CorpusCandidate result = service.approve(staged.id(), null, "reviewer-1");

        assertThat(result.status()).isEqualTo(CandidateStatus.APPROVED);
        assertThat(result.reviewedBy()).isEqualTo("reviewer-1");
        var match = registry.match("governance:task",
                "__test_assignee__, urgently please handle __test_task__");
        assertThat(match).isInstanceOf(io.casehub.template.registry.TemplateMatch.Matched.class);
    }

    @Test
    void approve_namespace_requiresRationale() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:new", "new_act",
                "introducing ${concept}",
                CandidateType.NAMESPACE, CandidateStatus.STAGED));

        assertThatThrownBy(() -> service.approve(staged.id(), null, "reviewer-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rationale");
    }

    @Test
    void approve_namespace_succeedsWithRationale() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:new", "new_act",
                "introducing ${concept}",
                CandidateType.NAMESPACE, CandidateStatus.STAGED));

        CorpusCandidate result = service.approve(staged.id(), "New domain needed", "reviewer-1");

        assertThat(result.status()).isEqualTo(CandidateStatus.APPROVED);
        assertThat(registry.namespaces()).contains("governance:new");
    }

    @Test
    void deactivate_removesFromRegistry() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));
        service.approve(staged.id(), null, "reviewer-1");
        assertThat(candidateStore.find(staged.id()).get().status()).isEqualTo(CandidateStatus.APPROVED);

        CorpusCandidate deactivated = service.deactivate(staged.id(), "reviewer-1");

        assertThat(deactivated.status()).isEqualTo(CandidateStatus.DEACTIVATED);
        var match = registry.match("governance:task",
                "__test_assignee__, urgently please handle __test_task__");
        assertThat(match).isNotInstanceOf(io.casehub.template.registry.TemplateMatch.Matched.class);
    }

    @Test
    void reject_setsRejectionReason() {
        CorpusCandidate staged = candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));

        CorpusCandidate rejected = service.reject(staged.id(), "Duplicate intent", "reviewer-1");

        assertThat(rejected.status()).isEqualTo(CandidateStatus.REJECTED);
        assertThat(rejected.rejectionReason()).isEqualTo("Duplicate intent");
    }

    @Test
    void approveValidated_approvesPassingCandidates() {
        candidateStore.put(candidate("governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));
        candidateStore.put(candidate("governance:task", "assignment",
                "${assignee} ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED));

        var result = service.approveValidated("governance:task", "reviewer-1");

        assertThat(result.approvedCount()).isEqualTo(1);
        assertThat(result.failures()).hasSize(1);
        assertThat(result.failures().get(0).failureReason()).contains("literal anchor");
    }

    static CorpusCandidate candidate(String namespace, String templateName,
                                      String pattern, CandidateType type,
                                      CandidateStatus status) {
        return new CorpusCandidate(null, namespace, templateName, pattern,
                type, status, null, List.of(),
                null, "test-actor", null, null, "default", null, null);
    }
}
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=CorpusApprovalServiceTest`
Expected: FAIL — class does not exist

- [ ] **Step 4: Implement CorpusApprovalService**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.ApprovalResult;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CandidateValidation;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageDispatcher;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateNamespace;
import io.casehub.template.registry.TemplateSchema;
import io.casehub.yaml.core.resolver.VariableConstraint;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class CorpusApprovalService {

    private final CorpusCandidateStore candidateStore;
    private final CorpusCandidateValidator validator;
    private final InMemoryTemplateRegistry registry;
    private final GovernanceActCatalogue catalogue;
    private final MessageDispatcher dispatcher;

    public CorpusApprovalService(CorpusCandidateStore candidateStore,
                                  CorpusCandidateValidator validator,
                                  InMemoryTemplateRegistry registry,
                                  GovernanceActCatalogue catalogue,
                                  MessageDispatcher dispatcher) {
        this.candidateStore = candidateStore;
        this.validator = validator;
        this.registry = registry;
        this.catalogue = catalogue;
        this.dispatcher = dispatcher;
    }

    public CorpusCandidate approve(UUID candidateId, String rationale, String reviewerId) {
        CorpusCandidate candidate = candidateStore.find(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("Candidate not found: " + candidateId));

        if (candidate.candidateType() == CandidateType.NAMESPACE && (rationale == null || rationale.isBlank())) {
            throw new IllegalArgumentException("NAMESPACE candidates require a rationale for approval");
        }

        CandidateValidation validation = validator.validate(candidate, registry);
        if (!validation.passed()) {
            throw new IllegalArgumentException("Validation failed: " + validation.failureReason());
        }

        CorpusCandidate approved = persist(candidate, CandidateStatus.APPROVED, reviewerId, null);
        hotLoad(candidate);
        registerCatalogue(candidate);
        return approved;
    }

    public ApprovalResult approveValidated(String namespace, String reviewerId) {
        List<CorpusCandidate> staged = candidateStore.findByNamespaceAndStatus(namespace, CandidateStatus.STAGED);
        List<CandidateValidation> initialResults = validator.validateBatch(staged, registry);

        List<UUID> approvedIds = new ArrayList<>();
        List<CandidateValidation> failures = new ArrayList<>();
        int skipped = 0;

        for (int i = 0; i < staged.size(); i++) {
            CandidateValidation initial = initialResults.get(i);
            if (!initial.passed()) {
                failures.add(initial);
                continue;
            }

            CorpusCandidate candidate = staged.get(i);
            CandidateValidation revalidation = validator.validate(candidate, registry);
            if (!revalidation.passed()) {
                failures.add(revalidation);
                skipped++;
                continue;
            }

            persist(candidate, CandidateStatus.APPROVED, reviewerId, null);
            hotLoad(candidate);
            registerCatalogue(candidate);
            approvedIds.add(candidate.id());
        }

        return new ApprovalResult(approvedIds.size(), skipped, approvedIds, failures);
    }

    public CorpusCandidate deactivate(UUID candidateId, String reviewerId) {
        CorpusCandidate candidate = candidateStore.find(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("Candidate not found: " + candidateId));

        CorpusCandidate deactivated = persist(candidate, CandidateStatus.DEACTIVATED, reviewerId, null);
        removeFromRegistry(candidate);
        return deactivated;
    }

    public CorpusCandidate reject(UUID candidateId, String reason, String reviewerId) {
        CorpusCandidate candidate = candidateStore.find(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("Candidate not found: " + candidateId));
        return persist(candidate, CandidateStatus.REJECTED, reviewerId, reason);
    }

    private CorpusCandidate persist(CorpusCandidate candidate, CandidateStatus newStatus,
                                     String reviewerId, String rejectionReason) {
        CorpusCandidate updated = new CorpusCandidate(candidate.id(), candidate.namespace(),
                candidate.templateName(), candidate.pattern(), candidate.candidateType(),
                newStatus, candidate.variables(), candidate.applicableTypes(),
                candidate.sourceMessageId(), candidate.createdBy(), reviewerId,
                rejectionReason, candidate.tenancyId(), candidate.createdAt(), Instant.now());
        return candidateStore.put(updated);
    }

    private void hotLoad(CorpusCandidate candidate) {
        Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
        String ns = candidate.namespace();

        if (registry.namespaces().contains(ns)) {
            for (TemplateSchema schema : registry.schemas(ns)) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                if (schema.name().equals(candidate.templateName())) {
                    patterns.add(candidate.pattern());
                }
                defs.put(schema.name(), new TemplateDefinition(schema.name(), patterns,
                        schema.variables(), null));
            }
        }

        if (!defs.containsKey(candidate.templateName())) {
            Map<String, VariableConstraint> vars = CorpusCandidateValidator.parseVariables(candidate.variables());
            defs.put(candidate.templateName(), new TemplateDefinition(
                    candidate.templateName(), List.of(candidate.pattern()), vars, null));
        }

        registry.replaceOrRegister(new TemplateNamespace(ns, defs, "en"));
    }

    private void registerCatalogue(CorpusCandidate candidate) {
        String qualifiedName = candidate.namespace() + ":" + candidate.templateName();
        if (catalogue.findByQualifiedName(qualifiedName).isEmpty()) {
            catalogue.register(new GovernanceActTemplate(candidate.namespace(),
                    candidate.templateName(), List.of(), candidate.applicableTypes()));
        }
    }

    private void removeFromRegistry(CorpusCandidate candidate) {
        String ns = candidate.namespace();
        if (!registry.namespaces().contains(ns)) return;

        Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
        boolean templateRemoved = false;
        boolean namespaceEmpty = true;

        for (TemplateSchema schema : registry.schemas(ns)) {
            if (schema.name().equals(candidate.templateName())) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                patterns.remove(candidate.pattern());
                if (patterns.isEmpty()) {
                    templateRemoved = true;
                    catalogue.deregister(ns + ":" + candidate.templateName());
                    continue;
                }
                defs.put(schema.name(), new TemplateDefinition(schema.name(), patterns,
                        schema.variables(), null));
            } else {
                defs.put(schema.name(), new TemplateDefinition(schema.name(), schema.patterns(),
                        schema.variables(), null));
            }
            namespaceEmpty = false;
        }

        if (namespaceEmpty || defs.isEmpty()) {
            registry.deregister(ns);
            for (var template : catalogue.findByNamespace(ns)) {
                catalogue.deregister(template.qualifiedName());
            }
        } else {
            registry.replaceOrRegister(new TemplateNamespace(ns, defs, "en"));
        }
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest=CorpusApprovalServiceTest`
Expected: PASS

- [ ] **Step 6: Run all runtime-core governance tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime-core -Dtest='io.casehub.qhorus.runtime.governance.*'`
Expected: all PASS

- [ ] **Step 7: Run `mvn install` from project root (API change)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn install -DskipTests`

- [ ] **Step 8: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/ApprovalResult.java \
        runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/CorpusApprovalService.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/CorpusApprovalServiceTest.java
git commit -m "feat(#557): CorpusApprovalService with hot-load, deactivation cascade, batch approval Refs #557"
```

---

## Batch 3: Infrastructure + MCP tools

### Task 5: JPA entity, migration, CDI wrappers, config, bootstrap augmentation

**Files:**
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/CorpusCandidateEntity.java`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/JpaCorpusCandidateStore.java`
- Create: `runtime/src/main/resources/db/qhorus/migration/V63__corpus_candidate.sql`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCorpusExpansionService.java`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCorpusCandidateValidator.java`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCorpusApprovalService.java`
- Modify: `runtime/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java`
- Modify: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrap.java`

**Interfaces:**
- Consumes: All api/ types (Task 1), all runtime-core POJOs (Tasks 3-4)
- Produces: CDI beans injectable by MCP tool layer (Task 6)

- [ ] **Step 1: Write V63 migration**

Create `runtime/src/main/resources/db/qhorus/migration/V63__corpus_candidate.sql`:

```sql
CREATE TABLE corpus_candidate (
    id              UUID PRIMARY KEY,
    namespace       VARCHAR(255) NOT NULL,
    template_name   VARCHAR(255) NOT NULL,
    pattern         TEXT NOT NULL,
    candidate_type  VARCHAR(20)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    variables       TEXT,
    applicable_types VARCHAR(255),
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

- [ ] **Step 2: Write CorpusCandidateEntity**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.message.MessageType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity(name = "CorpusCandidate")
@Table(name = "corpus_candidate")
public class CorpusCandidateEntity {

    @Id public UUID id;

    @Column(nullable = false) public String namespace;
    @Column(name = "template_name", nullable = false) public String templateName;
    @Column(nullable = false, columnDefinition = "TEXT") public String pattern;

    @Enumerated(EnumType.STRING)
    @Column(name = "candidate_type", nullable = false) public CandidateType candidateType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false) public CandidateStatus status;

    @Column(columnDefinition = "TEXT") public String variables;

    @Column(name = "applicable_types") public String applicableTypes;

    @Column(name = "source_message_id") public Long sourceMessageId;
    @Column(name = "created_by", nullable = false) public String createdBy;
    @Column(name = "reviewed_by") public String reviewedBy;
    @Column(name = "rejection_reason", columnDefinition = "TEXT") public String rejectionReason;
    @Column(name = "tenancy_id", nullable = false) public String tenancyId;
    @Column(name = "created_at", nullable = false) public Instant createdAt;
    @Column(name = "reviewed_at") public Instant reviewedAt;

    @PrePersist
    void prePersist() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
        if (tenancyId == null) tenancyId = "default";
    }

    public CorpusCandidate toDomain() {
        List<MessageType> types = applicableTypes != null
                ? MessageType.parseTypes(applicableTypes).stream().toList()
                : List.of();
        return new CorpusCandidate(id, namespace, templateName, pattern,
                candidateType, status, variables, types, sourceMessageId,
                createdBy, reviewedBy, rejectionReason, tenancyId, createdAt, reviewedAt);
    }

    public static CorpusCandidateEntity fromDomain(CorpusCandidate c) {
        CorpusCandidateEntity e = new CorpusCandidateEntity();
        e.id = c.id();
        e.namespace = c.namespace();
        e.templateName = c.templateName();
        e.pattern = c.pattern();
        e.candidateType = c.candidateType();
        e.status = c.status();
        e.variables = c.variables();
        e.applicableTypes = c.applicableTypes() != null && !c.applicableTypes().isEmpty()
                ? MessageType.serializeTypes(new java.util.LinkedHashSet<>(c.applicableTypes()))
                : null;
        e.sourceMessageId = c.sourceMessageId();
        e.createdBy = c.createdBy();
        e.reviewedBy = c.reviewedBy();
        e.rejectionReason = c.rejectionReason();
        e.tenancyId = c.tenancyId();
        e.createdAt = c.createdAt();
        e.reviewedAt = c.reviewedAt();
        return e;
    }
}
```

- [ ] **Step 3: Write JpaCorpusCandidateStore**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class JpaCorpusCandidateStore implements CorpusCandidateStore {

    @Inject CurrentPrincipal currentPrincipal;

    @Inject @io.quarkus.hibernate.orm.PersistenceUnit("qhorus")
    EntityManager em;

    @Override @Transactional
    public CorpusCandidate put(CorpusCandidate candidate) {
        CorpusCandidateEntity e = CorpusCandidateEntity.fromDomain(candidate);
        if (e.tenancyId == null) e.tenancyId = currentPrincipal.tenancyId();
        em.merge(e);
        return e.toDomain();
    }

    @Override
    public Optional<CorpusCandidate> find(UUID id) {
        CorpusCandidateEntity e = em.find(CorpusCandidateEntity.class, id);
        return e != null ? Optional.of(e.toDomain()) : Optional.empty();
    }

    @Override
    public List<CorpusCandidate> findByStatus(CandidateStatus status) {
        String tid = currentPrincipal.tenancyId();
        return em.createQuery("SELECT e FROM CorpusCandidate e WHERE e.status = ?1 AND e.tenancyId = ?2",
                        CorpusCandidateEntity.class)
                .setParameter(1, status).setParameter(2, tid)
                .getResultList().stream().map(CorpusCandidateEntity::toDomain).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespace(String namespace) {
        String tid = currentPrincipal.tenancyId();
        return em.createQuery("SELECT e FROM CorpusCandidate e WHERE e.namespace = ?1 AND e.tenancyId = ?2",
                        CorpusCandidateEntity.class)
                .setParameter(1, namespace).setParameter(2, tid)
                .getResultList().stream().map(CorpusCandidateEntity::toDomain).toList();
    }

    @Override
    public List<CorpusCandidate> findByNamespaceAndStatus(String namespace, CandidateStatus status) {
        String tid = currentPrincipal.tenancyId();
        return em.createQuery("SELECT e FROM CorpusCandidate e WHERE e.namespace = ?1 AND e.status = ?2 AND e.tenancyId = ?3",
                        CorpusCandidateEntity.class)
                .setParameter(1, namespace).setParameter(2, status).setParameter(3, tid)
                .getResultList().stream().map(CorpusCandidateEntity::toDomain).toList();
    }

    @Override
    public List<CorpusCandidate> findApproved() {
        return findByStatus(CandidateStatus.APPROVED);
    }

    @Override @Transactional
    public void delete(UUID id) {
        CorpusCandidateEntity e = em.find(CorpusCandidateEntity.class, id);
        if (e != null) em.remove(e);
    }
}
```

- [ ] **Step 4: Add CorpusExpansion config to QhorusConfig**

Add to `QhorusConfig.java`:

```java
CorpusExpansion corpusExpansion();

interface CorpusExpansion {
    @WithDefault("true")
    boolean enabled();

    @WithDefault("0.8")
    double qualityThreshold();
}
```

- [ ] **Step 5: Write CDI wrappers**

`CdiCorpusExpansionService.java`:
```java
package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.governance.CorpusExpansionService;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiCorpusExpansionService extends CorpusExpansionService {
    @Inject
    public CdiCorpusExpansionService(GovernanceMatchReader matchReader,
                                      CorpusCandidateStore candidateStore,
                                      GovernanceActMatchingService matchingService) {
        super(matchReader, candidateStore, matchingService);
    }
    CdiCorpusExpansionService() { super(null, null, null); }
}
```

`CdiCorpusCandidateValidator.java`:
```java
package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.qhorus.runtime.governance.CorpusCandidateValidator;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiCorpusCandidateValidator extends CorpusCandidateValidator {
    @Inject
    public CdiCorpusCandidateValidator(QhorusConfig config) {
        super(config.corpusExpansion().qualityThreshold());
    }
    CdiCorpusCandidateValidator() { super(0.8); }
}
```

`CdiCorpusApprovalService.java`:
```java
package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.message.MessageDispatcher;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.governance.CorpusApprovalService;
import io.casehub.qhorus.runtime.governance.CorpusCandidateValidator;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiCorpusApprovalService extends CorpusApprovalService {
    @Inject
    public CdiCorpusApprovalService(CorpusCandidateStore candidateStore,
                                     CorpusCandidateValidator validator,
                                     InMemoryTemplateRegistry registry,
                                     GovernanceActCatalogue catalogue,
                                     MessageDispatcher dispatcher) {
        super(candidateStore, validator, registry, catalogue, dispatcher);
    }
    CdiCorpusApprovalService() { super(null, null, null, null, null); }
}
```

- [ ] **Step 6: Augment GovernanceCorpusBootstrap with DB candidate loading**

Add to `GovernanceCorpusBootstrap.java` after the `loadCorpus(registry)` call in `onStartup()`:

```java
@Inject CorpusCandidateStore candidateStore;
@Inject GovernanceActCatalogue catalogue;
```

After `loadCorpus(registry);` in `onStartup()`, add:

```java
loadApprovedCandidates(registry, candidateStore, catalogue);
```

New method:

```java
void loadApprovedCandidates(InMemoryTemplateRegistry registry,
                            CorpusCandidateStore candidateStore,
                            GovernanceActCatalogue catalogue) {
    List<CorpusCandidate> approved = candidateStore.findApproved();
    if (approved.isEmpty()) return;

    Map<String, List<CorpusCandidate>> byNamespace = approved.stream()
            .collect(java.util.stream.Collectors.groupingBy(CorpusCandidate::namespace));

    int loaded = 0;
    for (var entry : byNamespace.entrySet()) {
        String ns = entry.getKey();
        List<CorpusCandidate> candidates = entry.getValue();

        Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
        if (registry.namespaces().contains(ns)) {
            for (TemplateSchema schema : registry.schemas(ns)) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                for (CorpusCandidate c : candidates) {
                    if (c.templateName().equals(schema.name()) && !patterns.contains(c.pattern())) {
                        patterns.add(c.pattern());
                        loaded++;
                    }
                }
                defs.put(schema.name(), new TemplateDefinition(schema.name(), patterns,
                        schema.variables(), null));
            }
        }

        for (CorpusCandidate c : candidates) {
            if (!defs.containsKey(c.templateName())) {
                Map<String, VariableConstraint> vars = CorpusCandidateValidator.parseVariables(c.variables());
                defs.put(c.templateName(), new TemplateDefinition(c.templateName(),
                        List.of(c.pattern()), vars, null));
                loaded++;
            }
            String qualifiedName = c.namespace() + ":" + c.templateName();
            if (catalogue.findByQualifiedName(qualifiedName).isEmpty()) {
                catalogue.register(new GovernanceActTemplate(c.namespace(),
                        c.templateName(), List.of(), c.applicableTypes()));
            }
        }

        if (!defs.isEmpty()) {
            registry.replaceOrRegister(new TemplateNamespace(ns, defs, "en"));
        }
    }
    if (loaded > 0) {
        LOG.infof("Governance corpus: %d DB-approved patterns loaded across %d namespace(s)",
                loaded, byNamespace.size());
    }
}
```

- [ ] **Step 7: Run `mvn install` from project root**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn install -DskipTests`

- [ ] **Step 8: Run runtime module tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime`
Expected: existing tests PASS. The new CDI beans are wired but no tests exercise them yet (Task 6).

- [ ] **Step 9: Commit**

```bash
git add runtime/src/main/java/io/casehub/qhorus/runtime/governance/CorpusCandidateEntity.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/governance/JpaCorpusCandidateStore.java \
        runtime/src/main/resources/db/qhorus/migration/V63__corpus_candidate.sql \
        runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCorpusExpansionService.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCorpusCandidateValidator.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCorpusApprovalService.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrap.java
git commit -m "feat(#557): JPA entity, migration V63, CDI wrappers, bootstrap augmentation Refs #557"
```

---

### Task 6: MCP tool surface + integration tests

**Files:**
- Create: `graphql/src/main/java/io/casehub/qhorus/graphql/governance/CorpusExpansionMcpService.java`
- Test: `runtime/src/test/java/io/casehub/qhorus/runtime/governance/CorpusExpansionIntegrationTest.java`
- Test: `runtime/src/test/java/io/casehub/qhorus/runtime/governance/SentinelMarkerIntegrationTest.java`

**Interfaces:**
- Consumes: All CDI beans from Task 5, all API records
- Produces: 11 MCP tools exposed via `@McpDomain("qhorus/corpus-expansion")`

- [ ] **Step 1: Write CorpusExpansionMcpService**

```java
package io.casehub.qhorus.graphql.governance;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.governance.*;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.qhorus.runtime.governance.CorpusApprovalService;
import io.casehub.qhorus.runtime.governance.CorpusCandidateValidator;
import io.casehub.qhorus.runtime.governance.CorpusExpansionService;
import io.casehub.template.registry.CorpusQualityHarness;
import io.casehub.template.registry.CorpusQualityReport;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateSchema;
import io.casehub.template.registry.VariationFixture;
import io.casehub.template.registry.VariationSeeder;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@McpDomain(value = "qhorus/corpus-expansion", app = "qhorus",
           summary = "Governance corpus expansion — discover, generate, validate, stage, approve patterns")
public class CorpusExpansionMcpService {

    @Inject CorpusExpansionService expansionService;
    @Inject CorpusCandidateValidator validator;
    @Inject CorpusApprovalService approvalService;
    @Inject CorpusCandidateStore candidateStore;
    @Inject InMemoryTemplateRegistry registry;
    @Inject Instance<VariationSeeder> seederInstance;
    @Inject CurrentPrincipal currentPrincipal;

    @PlatformQuery("List unmatched messages from the normative ledger — deduped by content, ordered by frequency")
    public List<UnmatchedMessage> listUnmatchedMessages(Optional<UUID> channelId,
                                                         Optional<Long> afterEntryId,
                                                         Optional<Integer> limit) {
        return expansionService.listUnmatched(channelId.orElse(null), afterEntryId.orElse(null),
                limit.orElse(50), currentPrincipal.tenancyId());
    }

    @PlatformQuery("Suggest which template content should match — returns matched, near_miss, or new_template")
    public TemplateSuggestion suggestTemplate(String content, Optional<String> messageType) {
        MessageType type = messageType.map(mt -> MessageType.valueOf(mt.toUpperCase())).orElse(null);
        return expansionService.suggestTemplate(content, type);
    }

    @PlatformMutation("Generate pattern variations via LLM. Requires corpus-llm module on classpath")
    public List<String> generateVariations(String namespace, String templateName,
                                            Optional<Integer> count) {
        if (!seederInstance.isResolvable()) {
            throw new UnsupportedOperationException(
                    "generate_variations requires corpus-llm module on classpath");
        }
        TemplateSchema schema = registry.schema(namespace, templateName)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Template not found: " + namespace + ":" + templateName));
        TemplateDefinition def = new TemplateDefinition(schema.name(), schema.patterns(),
                schema.variables(), null);
        int n = count.orElse(10);
        List<String> result = seederInstance.get().seed(def, "en");
        return result.subList(0, Math.min(n, result.size()));
    }

    @PlatformQuery("Validate all STAGED candidates for a namespace — collision detection + quality check")
    public ValidationReport validateCandidates(String namespace) {
        List<CorpusCandidate> staged = candidateStore.findByNamespaceAndStatus(
                namespace, CandidateStatus.STAGED);
        List<CandidateValidation> results = validator.validateBatch(staged, registry);
        int pass = (int) results.stream().filter(CandidateValidation::passed).count();
        List<CollisionDetail> collisions = new ArrayList<>();
        return new ValidationReport(namespace, results, pass, results.size() - pass, collisions);
    }

    @PlatformMutation("Stage a candidate pattern for review. candidateType: PATTERN, TEMPLATE, NAMESPACE")
    public CorpusCandidate stageCandidate(String namespace, String templateName, String pattern,
                                           String candidateType, Optional<String> variables,
                                           Optional<String> applicableTypes,
                                           Optional<Long> sourceMessageId) {
        CandidateType type = CandidateType.valueOf(candidateType.toUpperCase());
        List<MessageType> types = applicableTypes
                .filter(s -> !s.isBlank())
                .map(s -> MessageType.parseTypes(s).stream().toList())
                .orElse(List.of());
        return expansionService.stageCandidate(namespace, templateName, pattern, type,
                variables.orElse(null), types, sourceMessageId.orElse(null),
                currentPrincipal.actorId(), currentPrincipal.tenancyId());
    }

    @PlatformQuery("List candidates filtered by status, namespace, or template name")
    public List<CorpusCandidate> listCandidates(Optional<String> status, Optional<String> namespace,
                                                 Optional<String> templateName) {
        if (namespace.isPresent() && status.isPresent()) {
            return candidateStore.findByNamespaceAndStatus(namespace.get(),
                    CandidateStatus.valueOf(status.get().toUpperCase()));
        }
        if (namespace.isPresent()) return candidateStore.findByNamespace(namespace.get());
        if (status.isPresent()) return candidateStore.findByStatus(
                CandidateStatus.valueOf(status.get().toUpperCase()));
        return candidateStore.findByStatus(CandidateStatus.STAGED);
    }

    @PlatformMutation("Approve a single candidate — validates, hot-loads into registry, persists. NAMESPACE requires rationale")
    public CorpusCandidate approveCandidate(UUID candidateId, Optional<String> rationale) {
        return approvalService.approve(candidateId, rationale.orElse(null),
                currentPrincipal.actorId());
    }

    @PlatformMutation("Batch-approve all STAGED candidates for a namespace that pass validation")
    public ApprovalResult approveValidated(String namespace) {
        return approvalService.approveValidated(namespace, currentPrincipal.actorId());
    }

    @PlatformMutation("Reject a candidate with reason")
    public CorpusCandidate rejectCandidate(UUID candidateId, String reason) {
        return approvalService.reject(candidateId, reason, currentPrincipal.actorId());
    }

    @PlatformMutation("Deactivate a previously approved candidate — removes from live registry")
    public CorpusCandidate deactivateCandidate(UUID candidateId) {
        return approvalService.deactivate(candidateId, currentPrincipal.actorId());
    }

    @PlatformQuery("Full corpus quality report for a namespace")
    public CorpusQualityReport corpusQualityReport(String namespace) {
        List<TemplateSchema> schemas = registry.schemas(namespace);
        List<VariationFixture> fixtures = new ArrayList<>();
        for (TemplateSchema schema : schemas) {
            for (String pattern : schema.patterns()) {
                String testInput = substituteTestValues(pattern, schema.variables());
                fixtures.add(new VariationFixture(schema.name(), testInput, true, Map.of()));
            }
        }
        List<CorpusCandidate> staged = candidateStore.findByNamespaceAndStatus(
                namespace, CandidateStatus.STAGED);
        InMemoryTemplateRegistry tempRegistry = new InMemoryTemplateRegistry();
        // Build temp registry with existing + staged candidates merged
        for (String ns : registry.namespaces()) {
            var schemas = registry.schemas(ns);
            var defs = new java.util.LinkedHashMap<String, TemplateDefinition>();
            for (TemplateSchema schema : schemas) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                if (ns.equals(namespace)) {
                    staged.stream().filter(c -> c.templateName().equals(schema.name()))
                            .forEach(c -> patterns.add(c.pattern()));
                }
                defs.put(schema.name(), new TemplateDefinition(schema.name(), patterns, schema.variables(), null));
            }
            if (ns.equals(namespace)) {
                for (CorpusCandidate c : staged) {
                    if (!defs.containsKey(c.templateName())) {
                        var vars = CorpusCandidateValidator.parseVariables(c.variables());
                        defs.put(c.templateName(), new TemplateDefinition(c.templateName(),
                                List.of(c.pattern()), vars, null));
                    }
                }
            }
            tempRegistry.register(new io.casehub.template.registry.TemplateNamespace(ns, defs, "en"));
        }
        for (CorpusCandidate c : staged) {
            var vars = CorpusCandidateValidator.parseVariables(c.variables());
            String testInput = substituteTestValues(c.pattern(), vars);
            fixtures.add(new VariationFixture(c.templateName(), testInput, true, Map.of()));
        }
        CorpusQualityHarness harness = new CorpusQualityHarness(tempRegistry);
        return harness.evaluate(namespace, fixtures);
    }

    private static String substituteTestValues(String pattern,
                                                Map<String, ? extends Object> variables) {
        String result = pattern;
        for (var entry : variables.entrySet()) {
            String placeholder = "${" + entry.getKey() + "}";
            result = result.replace(placeholder, "__test_" + entry.getKey() + "__");
        }
        return result;
    }
}
```

- [ ] **Step 2: Write CorpusExpansionIntegrationTest**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.CandidateStatus;
import io.casehub.qhorus.api.governance.CandidateType;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.qhorus.api.store.CorpusCandidateStore;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateMatch;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
@TestTransaction
class CorpusExpansionIntegrationTest {

    @Inject CorpusCandidateStore candidateStore;
    @Inject CorpusApprovalService approvalService;
    @Inject InMemoryTemplateRegistry registry;

    @Test
    void fullPipeline_stage_approve_hotLoad() {
        CorpusCandidate staged = candidateStore.put(new CorpusCandidate(
                null, "governance:task", "assignment",
                "${assignee}, urgently please handle ${task}",
                CandidateType.PATTERN, CandidateStatus.STAGED, null, List.of(),
                null, "test-actor", null, null, "default", null, null));

        CorpusCandidate approved = approvalService.approve(staged.id(), null, "reviewer");

        assertThat(approved.status()).isEqualTo(CandidateStatus.APPROVED);
        TemplateMatch match = registry.match("governance:task",
                "__test_assignee__, urgently please handle __test_task__");
        assertThat(match).isInstanceOf(TemplateMatch.Matched.class);
    }
}
```

- [ ] **Step 3: Run integration tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime -Dtest=CorpusExpansionIntegrationTest`
Expected: PASS

- [ ] **Step 4: Run full build**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install`
Expected: all tests PASS across all modules

- [ ] **Step 5: Commit**

```bash
git add graphql/src/main/java/io/casehub/qhorus/graphql/governance/CorpusExpansionMcpService.java \
        runtime/src/test/java/io/casehub/qhorus/runtime/governance/CorpusExpansionIntegrationTest.java
git commit -m "feat(#557): MCP tool surface and integration tests for corpus expansion Refs #557"
```

---

## Batch 4: Optional LLM module

### Task 7: LlmVariationSeeder module

**Files:**
- Create: `corpus-llm/pom.xml`
- Create: `corpus-llm/src/main/java/io/casehub/qhorus/corpus/llm/LlmVariationSeeder.java`
- Modify: `pom.xml` (project root) — add `<module>corpus-llm</module>`
- Test: `corpus-llm/src/test/java/io/casehub/qhorus/corpus/llm/LlmVariationSeederTest.java`

**Interfaces:**
- Consumes: `VariationSeeder` SPI (platform template-registry-api), `TemplateDefinition`
- Produces: `LlmVariationSeeder` — activated by classpath presence, consumed by `CorpusExpansionMcpService.generateVariations()`

- [ ] **Step 1: Create corpus-llm/pom.xml**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>io.casehub</groupId>
        <artifactId>casehub-qhorus-parent</artifactId>
        <version>${revision}</version>
    </parent>

    <artifactId>casehub-qhorus-corpus-llm</artifactId>
    <name>CaseHub Qhorus — Corpus LLM</name>

    <dependencies>
        <dependency>
            <groupId>io.casehub</groupId>
            <artifactId>casehub-platform-template-registry-api</artifactId>
        </dependency>
        <dependency>
            <groupId>io.quarkiverse.langchain4j</groupId>
            <artifactId>quarkus-langchain4j-core</artifactId>
        </dependency>
        <dependency>
            <groupId>org.mockito</groupId>
            <artifactId>mockito-core</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.assertj</groupId>
            <artifactId>assertj-core</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>
</project>
```

- [ ] **Step 2: Write LlmVariationSeeder**

```java
package io.casehub.qhorus.corpus.llm;

import dev.langchain4j.model.chat.ChatLanguageModel;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.VariationSeeder;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@ApplicationScoped
public class LlmVariationSeeder implements VariationSeeder {

    private static final Pattern NUMBERED_LINE = Pattern.compile("^\\d+[.)\\s]+(.+)$", Pattern.MULTILINE);

    @Inject
    ChatLanguageModel model;

    LlmVariationSeeder() {}

    public LlmVariationSeeder(ChatLanguageModel model) {
        this.model = model;
    }

    @Override
    public List<String> seed(TemplateDefinition template, String language) {
        String prompt = buildPrompt(template, language, 10);
        String response = model.generate(prompt);
        return parseVariations(response);
    }

    String buildPrompt(TemplateDefinition template, String language, int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("Generate ").append(count).append(" natural language variations of the following template.\n\n");
        sb.append("Template name: ").append(template.name()).append("\n");
        sb.append("Language: ").append(language).append("\n\n");
        sb.append("Existing patterns:\n");
        for (String pattern : template.patterns()) {
            sb.append("- ").append(pattern).append("\n");
        }
        sb.append("\nVariable slots (MUST preserve exactly as written):\n");
        for (var entry : template.variables().entrySet()) {
            sb.append("- ${").append(entry.getKey()).append("}\n");
        }
        sb.append("\nRules:\n");
        sb.append("- Each variation must contain ALL ${variable} placeholders from the existing patterns\n");
        sb.append("- Vary sentence structure, phrasing, and tone\n");
        sb.append("- Maintain the same semantic meaning\n");
        sb.append("- Each variation must include at least one literal word (not a variable)\n");
        sb.append("- Output as a numbered list, one variation per line\n");
        return sb.toString();
    }

    static List<String> parseVariations(String response) {
        List<String> variations = new ArrayList<>();
        Matcher matcher = NUMBERED_LINE.matcher(response);
        while (matcher.find()) {
            String line = matcher.group(1).trim();
            if (!line.isBlank()) {
                variations.add(line);
            }
        }
        if (variations.isEmpty()) {
            for (String line : response.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.isBlank() && trimmed.contains("${")) {
                    variations.add(trimmed);
                }
            }
        }
        return variations;
    }
}
```

- [ ] **Step 3: Write CDI-free test with mock model**

```java
package io.casehub.qhorus.corpus.llm;

import dev.langchain4j.model.chat.ChatLanguageModel;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.yaml.core.resolver.VariableConstraint;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LlmVariationSeederTest {

    @Test
    void seed_parsesNumberedLines() {
        ChatLanguageModel model = mock(ChatLanguageModel.class);
        when(model.generate(anyString())).thenReturn(
                "1. ${assignee}, please take care of ${task}\n" +
                "2. ${task} is now yours, ${assignee}\n" +
                "3. ${assignee} — handle ${task} right away\n");
        LlmVariationSeeder seeder = new LlmVariationSeeder(model);
        TemplateDefinition def = new TemplateDefinition("assignment",
                List.of("${assignee}, please handle ${task}"),
                Map.of("assignee", VariableConstraint.string(),
                       "task", VariableConstraint.string()), null);

        List<String> result = seeder.seed(def, "en");

        assertThat(result).hasSize(3);
        assertThat(result).allMatch(v -> v.contains("${assignee}") && v.contains("${task}"));
    }

    @Test
    void buildPrompt_includesAllVariables() {
        LlmVariationSeeder seeder = new LlmVariationSeeder(null);
        TemplateDefinition def = new TemplateDefinition("assignment",
                List.of("${assignee}, please handle ${task}"),
                Map.of("assignee", VariableConstraint.string(),
                       "task", VariableConstraint.string()), null);

        String prompt = seeder.buildPrompt(def, "en", 10);

        assertThat(prompt).contains("${assignee}");
        assertThat(prompt).contains("${task}");
        assertThat(prompt).contains("Generate 10");
    }

    @Test
    void parseVariations_handlesFallbackFormat() {
        List<String> result = LlmVariationSeeder.parseVariations(
                "Here are the variations:\n" +
                "${assignee}, urgently handle ${task}\n" +
                "${task} needs ${assignee}'s attention\n");

        assertThat(result).hasSize(2);
    }
}
```

- [ ] **Step 4: Add module to parent pom.xml**

Add `<module>corpus-llm</module>` to the `<modules>` section of the root `pom.xml`.

- [ ] **Step 5: Run tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl corpus-llm`
Expected: all 3 tests PASS

- [ ] **Step 6: Run full build**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install`
Expected: all modules compile and test

- [ ] **Step 7: Commit**

```bash
git add corpus-llm/ pom.xml
git commit -m "feat(#557): LlmVariationSeeder optional module for LLM-backed pattern generation Refs #557"
```

---

## References

- [2026-12-01-corpus-expansion-tooling-design.md](../docs/specs/issue-557-corpus-expansion-tooling/2026-12-01-corpus-expansion-tooling-design.md) — design spec
- `runtime-core/.../GovernanceActDetector.java` — sentinel marker target
- `runtime/.../GovernanceCorpusBootstrap.java` — bootstrap augmentation target
- `runtime-core/.../GovernanceActMatchingService.java` — matching pipeline
- `runtime-core/.../PatternDiscriminator.java` — weak-pattern filter
- `api/.../GovernanceActCatalogue.java` — catalogue registration for new templates
- `platform/template-registry-api/.../CollisionDetector.java` — collision validation
- `platform/template-registry-api/.../CorpusQualityHarness.java` — quality evaluation
- `platform/template-registry-api/.../VariationSeeder.java` — SPI for LLM generation
- `persistence-memory/.../InMemoryGovernanceMatchReader.java` — reader implementation pattern
- `runtime/store/jpa/JpaReactionStore.java` — JPA store with named PU pattern
- GitHub #557 — focal issue

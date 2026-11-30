# Governance Act Template Catalogue — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #548 — normative governance act template catalogue
**Issue group:** #548

**Goal:** Extend the governance act catalogue from 3 to 11 templates and add a `GovernanceActCatalogue` interface with runtime lookup and registration.

**Architecture:** `GovernanceActCatalogue` interface in `api/governance/` with lookup methods. `DefaultGovernanceActCatalogue` POJO in `runtime-core/governance/` seeded from `BuiltInGovernanceActs`, with `ConcurrentHashMap` for thread-safe runtime registration. CDI wrapper in `runtime/cdi/`.

**Tech Stack:** Java 21, JUnit 5

## Global Constraints

- Java 21 records for data types
- All fields `FieldType.STRING` for now
- No platform template-registry dependency in `api/`
- Follow `ProtocolRegistry` pattern for registry structure
- Follow `CdiCausalGraphService` pattern for CDI wrapper

---

## Batch 1: Templates, catalogue interface, and runtime implementation

### Task 1: Add `qualifiedName()` to `GovernanceActTemplate` and extend `BuiltInGovernanceActs`

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActTemplate.java`
- Modify: `api/src/main/java/io/casehub/qhorus/api/governance/BuiltInGovernanceActs.java`
- Modify: `api/src/test/java/io/casehub/qhorus/api/governance/GovernanceActTemplateTest.java`
- Modify: `api/src/test/java/io/casehub/qhorus/api/governance/BuiltInGovernanceActsTest.java`

**Interfaces:**
- Produces: `GovernanceActTemplate.qualifiedName()` → `String` (returns `namespace() + ":" + name()`)
- Produces: `BuiltInGovernanceActs.COMPLETION_REPORT`, `REVIEW_REQUEST`, `ESCALATION`, `PROPOSAL`, `REJECTION`, `DELEGATION`, `IMPLICIT_COMMITMENT`, `IMPLICIT_AGREEMENT` — all `GovernanceActTemplate` constants
- Produces: `BuiltInGovernanceActs.ALL` — updated to 11 entries

- [ ] **Step 1: Write failing test for `qualifiedName()`**

```java
// In GovernanceActTemplateTest.java
@Test
void qualifiedName_combinesNamespaceAndName() {
    var template = new GovernanceActTemplate("governance:review", "vote", List.of(), List.of());
    assertEquals("governance:review:vote", template.qualifiedName());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActTemplateTest#qualifiedName_combinesNamespaceAndName -pl api`
Expected: FAIL — `qualifiedName()` method does not exist

- [ ] **Step 3: Add `qualifiedName()` method**

Add to `GovernanceActTemplate.java`:

```java
public String qualifiedName() {
    return namespace + ":" + name;
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActTemplateTest -pl api`
Expected: ALL PASS

- [ ] **Step 5: Write failing tests for new templates**

```java
// In BuiltInGovernanceActsTest.java
@Test
void all_containsElevenTemplates() {
    assertEquals(11, BuiltInGovernanceActs.ALL.size());
}

@Test
void all_hasNoDuplicateQualifiedNames() {
    var names = BuiltInGovernanceActs.ALL.stream()
            .map(GovernanceActTemplate::qualifiedName)
            .toList();
    assertEquals(names.size(), new java.util.HashSet<>(names).size());
}

@Test
void completionReport_applicableToDone() {
    assertEquals("governance:task", BuiltInGovernanceActs.COMPLETION_REPORT.namespace());
    assertEquals("completion_report", BuiltInGovernanceActs.COMPLETION_REPORT.name());
    assertTrue(BuiltInGovernanceActs.COMPLETION_REPORT.applicableTypes().contains(MessageType.DONE));
    assertTrue(BuiltInGovernanceActs.COMPLETION_REPORT.fields().stream()
            .filter(f -> f.name().equals("task")).findFirst().orElseThrow().required());
    assertTrue(BuiltInGovernanceActs.COMPLETION_REPORT.fields().stream()
            .filter(f -> f.name().equals("outcome")).findFirst().orElseThrow().required());
}

@Test
void reviewRequest_applicableToQuery() {
    assertEquals("governance:review", BuiltInGovernanceActs.REVIEW_REQUEST.namespace());
    assertTrue(BuiltInGovernanceActs.REVIEW_REQUEST.applicableTypes().contains(MessageType.QUERY));
}

@Test
void escalation_applicableToCommand() {
    assertEquals("governance:escalation", BuiltInGovernanceActs.ESCALATION.namespace());
    assertTrue(BuiltInGovernanceActs.ESCALATION.applicableTypes().contains(MessageType.COMMAND));
}

@Test
void proposal_applicableToPropose() {
    assertEquals("governance:negotiation", BuiltInGovernanceActs.PROPOSAL.namespace());
    assertTrue(BuiltInGovernanceActs.PROPOSAL.applicableTypes().contains(MessageType.PROPOSE));
}

@Test
void rejection_applicableToDecline() {
    assertEquals("governance:review", BuiltInGovernanceActs.REJECTION.namespace());
    assertTrue(BuiltInGovernanceActs.REJECTION.applicableTypes().contains(MessageType.DECLINE));
}

@Test
void delegation_applicableToHandoff() {
    assertEquals("governance:task", BuiltInGovernanceActs.DELEGATION.namespace());
    assertTrue(BuiltInGovernanceActs.DELEGATION.applicableTypes().contains(MessageType.HANDOFF));
}

@Test
void implicitCommitment_hasEmptyApplicableTypes() {
    assertEquals("governance:implicit", BuiltInGovernanceActs.IMPLICIT_COMMITMENT.namespace());
    assertTrue(BuiltInGovernanceActs.IMPLICIT_COMMITMENT.applicableTypes().isEmpty());
    assertTrue(BuiltInGovernanceActs.IMPLICIT_COMMITMENT.fields().stream()
            .filter(f -> f.name().equals("action")).findFirst().orElseThrow().required());
}

@Test
void implicitAgreement_hasEmptyApplicableTypes() {
    assertEquals("governance:implicit", BuiltInGovernanceActs.IMPLICIT_AGREEMENT.namespace());
    assertTrue(BuiltInGovernanceActs.IMPLICIT_AGREEMENT.applicableTypes().isEmpty());
}
```

- [ ] **Step 6: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=BuiltInGovernanceActsTest -pl api`
Expected: FAIL — new constants do not exist

- [ ] **Step 7: Add all 8 new template constants to `BuiltInGovernanceActs`**

```java
public static final GovernanceActTemplate COMPLETION_REPORT = new GovernanceActTemplate(
        "governance:task",
        "completion_report",
        List.of(
                new Field("task", FieldType.STRING, true),
                new Field("outcome", FieldType.STRING, true),
                new Field("evidence", FieldType.STRING, false)),
        List.of(MessageType.DONE));

public static final GovernanceActTemplate REVIEW_REQUEST = new GovernanceActTemplate(
        "governance:review",
        "review_request",
        List.of(
                new Field("artifact", FieldType.STRING, true),
                new Field("scope", FieldType.STRING, true),
                new Field("criteria", FieldType.STRING, false)),
        List.of(MessageType.QUERY));

public static final GovernanceActTemplate ESCALATION = new GovernanceActTemplate(
        "governance:escalation",
        "escalation",
        List.of(
                new Field("issue", FieldType.STRING, true),
                new Field("level", FieldType.STRING, true),
                new Field("reason", FieldType.STRING, false)),
        List.of(MessageType.COMMAND));

public static final GovernanceActTemplate PROPOSAL = new GovernanceActTemplate(
        "governance:negotiation",
        "proposal",
        List.of(
                new Field("action", FieldType.STRING, true),
                new Field("justification", FieldType.STRING, true),
                new Field("deadline", FieldType.STRING, false),
                new Field("alternatives", FieldType.STRING, false)),
        List.of(MessageType.PROPOSE));

public static final GovernanceActTemplate REJECTION = new GovernanceActTemplate(
        "governance:review",
        "rejection",
        List.of(
                new Field("reason", FieldType.STRING, true),
                new Field("alternative_suggested", FieldType.STRING, false),
                new Field("scope", FieldType.STRING, false)),
        List.of(MessageType.DECLINE));

public static final GovernanceActTemplate DELEGATION = new GovernanceActTemplate(
        "governance:task",
        "delegation",
        List.of(
                new Field("task", FieldType.STRING, true),
                new Field("delegate", FieldType.STRING, true),
                new Field("context", FieldType.STRING, false),
                new Field("constraints", FieldType.STRING, false)),
        List.of(MessageType.HANDOFF));

public static final GovernanceActTemplate IMPLICIT_COMMITMENT = new GovernanceActTemplate(
        "governance:implicit",
        "implicit_commitment",
        List.of(
                new Field("action", FieldType.STRING, true),
                new Field("deadline", FieldType.STRING, false),
                new Field("subject", FieldType.STRING, false)),
        List.of());

public static final GovernanceActTemplate IMPLICIT_AGREEMENT = new GovernanceActTemplate(
        "governance:implicit",
        "implicit_agreement",
        List.of(
                new Field("topic", FieldType.STRING, true),
                new Field("scope", FieldType.STRING, false)),
        List.of());

public static final List<GovernanceActTemplate> ALL = List.of(
        VOTE, APPROVAL, ASSIGNMENT,
        COMPLETION_REPORT, REVIEW_REQUEST, ESCALATION,
        PROPOSAL, REJECTION, DELEGATION,
        IMPLICIT_COMMITMENT, IMPLICIT_AGREEMENT);
```

- [ ] **Step 8: Run all api tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl api`
Expected: ALL PASS

- [ ] **Step 9: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActTemplate.java \
       api/src/main/java/io/casehub/qhorus/api/governance/BuiltInGovernanceActs.java \
       api/src/test/java/io/casehub/qhorus/api/governance/GovernanceActTemplateTest.java \
       api/src/test/java/io/casehub/qhorus/api/governance/BuiltInGovernanceActsTest.java
git commit -m "feat(#548): extend governance templates to 11 and add qualifiedName()

Refs #548"
```

### Task 2: Create `GovernanceActCatalogue` interface and `DefaultGovernanceActCatalogue` implementation

**Files:**
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActCatalogue.java`
- Create: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/DefaultGovernanceActCatalogue.java`
- Create: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/DefaultGovernanceActCatalogueTest.java`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiGovernanceActCatalogue.java`

**Interfaces:**
- Consumes: `GovernanceActTemplate.qualifiedName()` from Task 1
- Consumes: `BuiltInGovernanceActs.ALL` from Task 1
- Produces: `GovernanceActCatalogue` interface — `findByQualifiedName(String)`, `findByNamespace(String)`, `findByApplicableType(MessageType)`, `all()`, `register(GovernanceActTemplate)`, `deregister(String)`
- Produces: `DefaultGovernanceActCatalogue` — constructor takes `List<GovernanceActTemplate>` for built-ins
- Produces: `CdiGovernanceActCatalogue` — `@ApplicationScoped` CDI wrapper

- [ ] **Step 1: Write the `GovernanceActCatalogue` interface**

```java
package io.casehub.qhorus.api.governance;

import io.casehub.qhorus.api.message.MessageType;

import java.util.List;
import java.util.Optional;

public interface GovernanceActCatalogue {

    Optional<GovernanceActTemplate> findByQualifiedName(String qualifiedName);

    List<GovernanceActTemplate> findByNamespace(String namespace);

    List<GovernanceActTemplate> findByApplicableType(MessageType type);

    List<GovernanceActTemplate> all();

    void register(GovernanceActTemplate template);

    boolean deregister(String qualifiedName);
}
```

- [ ] **Step 2: Write failing tests for `DefaultGovernanceActCatalogue`**

```java
package io.casehub.qhorus.runtime.governance;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.governance.GovernanceActTemplate.Field;
import io.casehub.qhorus.api.governance.GovernanceActTemplate.FieldType;
import io.casehub.qhorus.api.message.MessageType;

class DefaultGovernanceActCatalogueTest {

    private DefaultGovernanceActCatalogue catalogue;

    @BeforeEach
    void setUp() {
        catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
    }

    @Test
    void findByQualifiedName_returnsBuiltIn() {
        var result = catalogue.findByQualifiedName("governance:review:vote");
        assertTrue(result.isPresent());
        assertEquals("vote", result.get().name());
    }

    @Test
    void findByQualifiedName_returnsEmptyForUnknown() {
        assertTrue(catalogue.findByQualifiedName("unknown:template").isEmpty());
    }

    @Test
    void findByNamespace_returnsAllInNamespace() {
        var results = catalogue.findByNamespace("governance:review");
        assertTrue(results.size() >= 3); // vote, approval, review_request, rejection
        assertTrue(results.stream().allMatch(t -> t.namespace().equals("governance:review")));
    }

    @Test
    void findByNamespace_returnsEmptyForUnknown() {
        assertTrue(catalogue.findByNamespace("unknown").isEmpty());
    }

    @Test
    void findByApplicableType_returnsDoneTemplates() {
        var results = catalogue.findByApplicableType(MessageType.DONE);
        assertFalse(results.isEmpty());
        assertTrue(results.stream().allMatch(t -> t.applicableTypes().contains(MessageType.DONE)));
    }

    @Test
    void findByApplicableType_excludesImplicitTemplates() {
        var results = catalogue.findByApplicableType(MessageType.DONE);
        assertTrue(results.stream().noneMatch(t -> t.namespace().equals("governance:implicit")));
    }

    @Test
    void all_returnsAllTemplates() {
        assertEquals(11, catalogue.all().size());
    }

    @Test
    void all_returnsUnmodifiableList() {
        assertThrows(UnsupportedOperationException.class,
                () -> catalogue.all().add(BuiltInGovernanceActs.VOTE));
    }

    @Test
    void register_addsNewTemplate() {
        var custom = new GovernanceActTemplate("custom:ns", "test",
                List.of(new Field("f", FieldType.STRING, true)),
                List.of(MessageType.STATUS));
        catalogue.register(custom);

        assertTrue(catalogue.findByQualifiedName("custom:ns:test").isPresent());
        assertEquals(12, catalogue.all().size());
    }

    @Test
    void register_throwsOnDuplicate() {
        assertThrows(IllegalArgumentException.class,
                () -> catalogue.register(BuiltInGovernanceActs.VOTE));
    }

    @Test
    void deregister_removesCustomTemplate() {
        var custom = new GovernanceActTemplate("custom:ns", "test",
                List.of(new Field("f", FieldType.STRING, true)),
                List.of());
        catalogue.register(custom);
        assertTrue(catalogue.deregister("custom:ns:test"));
        assertTrue(catalogue.findByQualifiedName("custom:ns:test").isEmpty());
    }

    @Test
    void deregister_returnsFalseForUnknown() {
        assertFalse(catalogue.deregister("unknown:template"));
    }

    @Test
    void deregister_throwsForBuiltIn() {
        assertThrows(IllegalStateException.class,
                () -> catalogue.deregister("governance:review:vote"));
    }

    @Test
    void concurrentRegistration_isThreadSafe() throws Exception {
        int threadCount = 10;
        var latch = new CountDownLatch(1);
        try (ExecutorService exec = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                exec.submit(() -> {
                    try {
                        latch.await();
                        catalogue.register(new GovernanceActTemplate(
                                "concurrent:ns", "template_" + idx,
                                List.of(new Field("f", FieldType.STRING, true)),
                                List.of()));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            latch.countDown();
            exec.shutdown();
            assertTrue(exec.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals(11 + threadCount, catalogue.all().size());
    }
}
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=DefaultGovernanceActCatalogueTest -pl runtime-core`
Expected: FAIL — class does not exist

- [ ] **Step 4: Implement `DefaultGovernanceActCatalogue`**

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class DefaultGovernanceActCatalogue implements GovernanceActCatalogue {

    private final ConcurrentHashMap<String, GovernanceActTemplate> registry = new ConcurrentHashMap<>();
    private final Set<String> builtInNames;

    public DefaultGovernanceActCatalogue(List<GovernanceActTemplate> builtIns) {
        builtInNames = builtIns.stream()
                .map(GovernanceActTemplate::qualifiedName)
                .collect(Collectors.toUnmodifiableSet());
        for (var t : builtIns) {
            registry.put(t.qualifiedName(), t);
        }
    }

    @Override
    public Optional<GovernanceActTemplate> findByQualifiedName(String qualifiedName) {
        return Optional.ofNullable(registry.get(qualifiedName));
    }

    @Override
    public List<GovernanceActTemplate> findByNamespace(String namespace) {
        return registry.values().stream()
                .filter(t -> t.namespace().equals(namespace))
                .toList();
    }

    @Override
    public List<GovernanceActTemplate> findByApplicableType(MessageType type) {
        return registry.values().stream()
                .filter(t -> t.applicableTypes().contains(type))
                .toList();
    }

    @Override
    public List<GovernanceActTemplate> all() {
        return List.copyOf(registry.values());
    }

    @Override
    public void register(GovernanceActTemplate template) {
        if (registry.putIfAbsent(template.qualifiedName(), template) != null) {
            throw new IllegalArgumentException(
                    "Template already registered: " + template.qualifiedName());
        }
    }

    @Override
    public boolean deregister(String qualifiedName) {
        if (builtInNames.contains(qualifiedName)) {
            throw new IllegalStateException(
                    "Cannot deregister built-in template: " + qualifiedName);
        }
        return registry.remove(qualifiedName) != null;
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=DefaultGovernanceActCatalogueTest -pl runtime-core`
Expected: ALL PASS

- [ ] **Step 6: Create CDI wrapper**

```java
package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.runtime.governance.DefaultGovernanceActCatalogue;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class CdiGovernanceActCatalogue extends DefaultGovernanceActCatalogue {

    public CdiGovernanceActCatalogue() {
        super(BuiltInGovernanceActs.ALL);
    }
}
```

- [ ] **Step 7: Run full build to verify everything compiles**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install -DskipTests`
Expected: BUILD SUCCESS

- [ ] **Step 8: Run all tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test`
Expected: ALL PASS

- [ ] **Step 9: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActCatalogue.java \
       runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/DefaultGovernanceActCatalogue.java \
       runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/DefaultGovernanceActCatalogueTest.java \
       runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiGovernanceActCatalogue.java
git commit -m "feat(#548): GovernanceActCatalogue interface and runtime implementation

Refs #548"
```

## References

- [2026-11-30-governance-act-catalogue-design.md] — design spec
- [GovernanceActTemplate.java] — existing template record
- [BuiltInGovernanceActs.java] — existing built-in templates
- [ProtocolRegistry.java] — registry pattern precedent
- [CdiCausalGraphService.java] — CDI wrapper pattern
- [GitHub #548] — focal issue
- [GitHub #551] — initial templates (foundation)

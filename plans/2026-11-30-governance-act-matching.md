# Governance Act Matching Infrastructure Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #547 — feat: pre-generated variation corpus for normative governance templates
**Issue group:** #547

**Goal:** Wire the platform's template matching engine into qhorus so governance act templates are deterministically matched against agent prose at dispatch time, with results recorded in the normative ledger.

**Architecture:** A `GovernanceActMatchingService` POJO (runtime-core) wraps `InMemoryTemplateRegistry` (platform) and `GovernanceActCatalogue` (api). A `GovernanceCorpusBootstrap` loads the committed YAML corpus files at startup. A `GovernanceActMatchingObserver` (MessageObserver, LOCAL) calls the service on each dispatched message and writes match results to the existing `MessageLedgerEntry` template columns.

**Tech Stack:** Java 21, Quarkus 3.32.2, casehub-platform-template-registry-api (CorpusLoader, InMemoryTemplateRegistry, TemplateMatch)

## Global Constraints

- Use `casehub-platform-template-registry-api` — no new matching engine
- Deterministic regex matching only — no LLM fallback, no langchain4j dependency
- Filter matching by `GovernanceActTemplate.applicableTypes()` — only attempt matching when message type is applicable
- Record results on existing `MessageLedgerEntry` template columns (V2010: template_namespace, template_name, template_fields, template_score) — no new migration
- Follow the runtime-core POJO + runtime/cdi wrapper pattern (like CausalGraphService)
- CDI-free unit tests for core logic, `@QuarkusTest` for integration

---

## Batch 1: Foundation — matching service and corpus loading

### Task 1: GovernanceActMatch result type and GovernanceActMatchingService POJO

**Files:**
- Create: `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActMatch.java`
- Create: `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingService.java`
- Modify: `runtime-core/pom.xml` (add template-registry-api dependency)
- Test: `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingServiceTest.java`

**Interfaces:**
- Consumes: `GovernanceActCatalogue` (api/governance/), `GovernanceActTemplate` (api/governance/), `UnifiedTemplateRegistry` (platform template-registry-api), `TemplateMatch` (platform)
- Produces: `GovernanceActMatch match(String content, MessageType messageType)` — called by Task 3's observer

- [ ] **Step 1: Add template-registry-api dependency to runtime-core/pom.xml**

Add to the `<dependencies>` section of `runtime-core/pom.xml`:

```xml
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-platform-template-registry-api</artifactId>
</dependency>
```

The version is managed by `${casehub.version}` in the parent BOM.

- [ ] **Step 2: Create GovernanceActMatch sealed interface**

Create `api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActMatch.java`:

```java
package io.casehub.qhorus.api.governance;

import java.util.Map;
import java.util.Objects;

public sealed interface GovernanceActMatch {

    record Matched(String namespace, String templateName,
                   Map<String, String> fields, double score)
            implements GovernanceActMatch {
        public Matched {
            Objects.requireNonNull(namespace);
            Objects.requireNonNull(templateName);
            fields = fields != null ? Map.copyOf(fields) : Map.of();
            if (score <= 0.0 || score > 1.0) {
                throw new IllegalArgumentException("Score must be in (0, 1.0]: " + score);
            }
        }
    }

    record NearMiss(String namespace, String suggestedTemplate,
                    String suggestedFormat) implements GovernanceActMatch {
        public NearMiss {
            Objects.requireNonNull(namespace);
            Objects.requireNonNull(suggestedTemplate);
            Objects.requireNonNull(suggestedFormat);
        }
    }

    record Unmatched() implements GovernanceActMatch {}
}
```

- [ ] **Step 3: Write failing tests for GovernanceActMatchingService**

Create `runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingServiceTest.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateNamespace;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GovernanceActMatchingServiceTest {

    private GovernanceActMatchingService service;

    @BeforeEach
    void setUp() {
        var registry = new InMemoryTemplateRegistry();

        for (String ns : List.of("task", "review", "escalation", "negotiation", "implicit")) {
            InputStream is = getClass().getClassLoader()
                    .getResourceAsStream("corpus/governance/" + ns + ".corpus.yaml");
            assertNotNull(is, "Corpus file missing: " + ns);
            registry.register(CorpusLoader.loadNamespace(is));
        }

        var catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
        service = new GovernanceActMatchingService(registry, catalogue);
    }

    @Test
    void matchesAssignment_command() {
        GovernanceActMatch result = service.match(
                "assigning bug-fix-123 to agent-alpha", MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:task", matched.namespace());
        assertEquals("assignment", matched.templateName());
        assertEquals("bug-fix-123", matched.fields().get("task"));
        assertEquals("agent-alpha", matched.fields().get("assignee"));
    }

    @Test
    void matchesCompletionReport_done() {
        GovernanceActMatch result = service.match(
                "bug-fix-123 is complete — all tests passing", MessageType.DONE);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:task", matched.namespace());
        assertEquals("completion_report", matched.templateName());
    }

    @Test
    void matchesVote_response() {
        GovernanceActMatch result = service.match(
                "I vote to approve the design", MessageType.RESPONSE);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:review", matched.namespace());
        assertEquals("vote", matched.templateName());
    }

    @Test
    void matchesProposal_propose() {
        GovernanceActMatch result = service.match(
                "I propose we migrate to PostgreSQL — it supports our query patterns better",
                MessageType.PROPOSE);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:negotiation", matched.namespace());
        assertEquals("proposal", matched.templateName());
    }

    @Test
    void filtersOutInapplicableTypes_assignmentOnQuery() {
        // "assigning X to Y" matches the assignment template, but assignment
        // only applies to COMMAND — a QUERY should not match it
        GovernanceActMatch result = service.match(
                "assigning bug-fix-123 to agent-alpha", MessageType.QUERY);
        // Should match review_request (QUERY applicable) or be unmatched
        // — NOT assignment
        if (result instanceof GovernanceActMatch.Matched m) {
            assertNotEquals("assignment", m.templateName());
        }
    }

    @Test
    void implicitCommitment_matchesAnyType() {
        // implicit_commitment has empty applicableTypes — matches all types
        GovernanceActMatch result = service.match(
                "I'll handle the deployment", MessageType.STATUS);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:implicit", matched.namespace());
        assertEquals("implicit_commitment", matched.templateName());
    }

    @Test
    void unmatched_arbitraryContent() {
        GovernanceActMatch result = service.match(
                "The weather is nice today", MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Unmatched.class, result);
    }

    @Test
    void nullContent_returnsUnmatched() {
        GovernanceActMatch result = service.match(null, MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Unmatched.class, result);
    }

    @Test
    void matchesEscalation_command() {
        GovernanceActMatch result = service.match(
                "escalating deployment failure to ops-lead",
                MessageType.COMMAND);
        assertInstanceOf(GovernanceActMatch.Matched.class, result);
        var matched = (GovernanceActMatch.Matched) result;
        assertEquals("governance:escalation", matched.namespace());
        assertEquals("escalation", matched.templateName());
    }
}
```

- [ ] **Step 4: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActMatchingServiceTest -pl runtime-core -am`
Expected: compilation failure — `GovernanceActMatchingService` does not exist

- [ ] **Step 5: Implement GovernanceActMatchingService**

Create `runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingService.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.template.registry.TemplateMatch;
import io.casehub.template.registry.UnifiedTemplateRegistry;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GovernanceActMatchingService {

    private final UnifiedTemplateRegistry registry;
    private final GovernanceActCatalogue catalogue;

    public GovernanceActMatchingService(UnifiedTemplateRegistry registry,
                                        GovernanceActCatalogue catalogue) {
        this.registry = registry;
        this.catalogue = catalogue;
    }

    public GovernanceActMatch match(String content, MessageType messageType) {
        if (content == null || content.isBlank()) {
            return new GovernanceActMatch.Unmatched();
        }

        Set<String> namespacesToSearch = resolveNamespaces(messageType);
        if (namespacesToSearch.isEmpty()) {
            return new GovernanceActMatch.Unmatched();
        }

        GovernanceActMatch.NearMiss bestNearMiss = null;

        for (String namespace : namespacesToSearch) {
            if (!registry.namespaces().contains(namespace)) {
                continue;
            }
            TemplateMatch result = registry.match(namespace, content);

            if (result instanceof TemplateMatch.Matched matched) {
                return new GovernanceActMatch.Matched(
                        matched.namespace(), matched.templateName(),
                        matched.fields(), matched.score());
            }
            if (result instanceof TemplateMatch.NearMiss nearMiss
                    && bestNearMiss == null) {
                bestNearMiss = new GovernanceActMatch.NearMiss(
                        nearMiss.namespace(), nearMiss.suggestedTemplate(),
                        nearMiss.suggestedFormat());
            }
        }

        if (bestNearMiss != null) {
            return bestNearMiss;
        }
        return new GovernanceActMatch.Unmatched();
    }

    public Set<String> resolveNamespaces(MessageType messageType) {
        Set<String> namespaces = new HashSet<>();

        List<GovernanceActTemplate> byType =
                catalogue.findByApplicableType(messageType);
        for (GovernanceActTemplate t : byType) {
            namespaces.add(t.namespace());
        }

        // Templates with empty applicableTypes match all message types
        for (GovernanceActTemplate t : catalogue.all()) {
            if (t.applicableTypes().isEmpty()) {
                namespaces.add(t.namespace());
            }
        }

        return namespaces;
    }
}
```

- [ ] **Step 6: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActMatchingServiceTest -pl runtime-core -am`
Expected: all 9 tests pass

- [ ] **Step 7: Commit**

```bash
git add api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActMatch.java \
        runtime-core/pom.xml \
        runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingService.java \
        runtime-core/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingServiceTest.java
git commit -m "feat(#547): GovernanceActMatch result type and matching service POJO

Deterministic regex matching against the governance corpus via platform
InMemoryTemplateRegistry. Filters candidates by GovernanceActTemplate
applicableTypes. Templates with empty applicableTypes match all types.

Refs #547"
```

### Task 2: GovernanceCorpusBootstrap and CDI wiring

**Files:**
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrap.java`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiGovernanceActMatchingService.java`
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusRegistryProducer.java`
- Modify: `runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java` (add Governance sub-interface)
- Modify: `runtime/pom.xml` (add template-registry-api dependency if needed)
- Test: `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrapTest.java`

**Interfaces:**
- Consumes: `CorpusLoader.loadNamespace(InputStream)` (platform), `BuiltInGovernanceActs.ALL` (api), `GovernanceActMatchingService` (Task 1)
- Produces: `@ApplicationScoped InMemoryTemplateRegistry` CDI bean (via producer), `@ApplicationScoped CdiGovernanceActMatchingService` CDI bean — both consumed by Task 3's observer

- [ ] **Step 1: Add Governance config sub-interface to QhorusConfig**

Add to `runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java`, inside the `QhorusConfig` interface body, alongside the other sub-interface accessors:

Add accessor method:
```java
Governance governance();
```

Add sub-interface:
```java
interface Governance {
    Matching matching();

    interface Matching {
        @WithDefault("true")
        boolean enabled();

        @WithName("log-unmatched")
        @WithDefault("true")
        boolean logUnmatched();
    }
}
```

- [ ] **Step 2: Add template-registry-api dependency to runtime/pom.xml**

Add to the `<dependencies>` section:

```xml
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-platform-template-registry-api</artifactId>
</dependency>
```

- [ ] **Step 3: Write failing test for GovernanceCorpusBootstrap**

Create `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrapTest.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateMatch;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GovernanceCorpusBootstrapTest {

    @Test
    void loadsAllFiveNamespaces() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        assertEquals(5, registry.namespaces().size());
        assertTrue(registry.namespaces().contains("governance:task"));
        assertTrue(registry.namespaces().contains("governance:review"));
        assertTrue(registry.namespaces().contains("governance:escalation"));
        assertTrue(registry.namespaces().contains("governance:negotiation"));
        assertTrue(registry.namespaces().contains("governance:implicit"));
    }

    @Test
    void loadedCorpusMatchesAssignment() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        TemplateMatch result = registry.match("governance:task",
                "assigning bug-fix to agent-alpha");
        assertInstanceOf(TemplateMatch.Matched.class, result);
        var matched = (TemplateMatch.Matched) result;
        assertEquals("assignment", matched.templateName());
    }

    @Test
    void loadedCorpusMatchesApproval() {
        var registry = new InMemoryTemplateRegistry();
        GovernanceCorpusBootstrap.loadCorpus(registry);

        TemplateMatch result = registry.match("governance:review",
                "I approve the design");
        assertInstanceOf(TemplateMatch.Matched.class, result);
    }
}
```

- [ ] **Step 4: Run test to verify it fails**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceCorpusBootstrapTest -pl runtime -am`
Expected: compilation failure — `GovernanceCorpusBootstrap` does not exist

- [ ] **Step 5: Implement GovernanceCorpusBootstrap**

Create `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrap.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateNamespace;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.io.InputStream;
import java.util.List;

@ApplicationScoped
public class GovernanceCorpusBootstrap {

    private static final Logger LOG = Logger.getLogger(GovernanceCorpusBootstrap.class);

    private static final List<String> CORPUS_FILES = List.of(
            "corpus/governance/task.corpus.yaml",
            "corpus/governance/review.corpus.yaml",
            "corpus/governance/escalation.corpus.yaml",
            "corpus/governance/negotiation.corpus.yaml",
            "corpus/governance/implicit.corpus.yaml");

    private final InMemoryTemplateRegistry registry;
    private final QhorusConfig config;

    @Inject
    public GovernanceCorpusBootstrap(InMemoryTemplateRegistry registry,
                                     QhorusConfig config) {
        this.registry = registry;
        this.config = config;
    }

    GovernanceCorpusBootstrap() {
        this.registry = null;
        this.config = null;
    }

    void onStartup(@Observes StartupEvent event) {
        if (!config.governance().matching().enabled()) {
            LOG.info("Governance act matching disabled");
            return;
        }
        loadCorpus(registry);
    }

    static void loadCorpus(InMemoryTemplateRegistry registry) {
        int loaded = 0;
        for (String path : CORPUS_FILES) {
            try {
                InputStream is = Thread.currentThread().getContextClassLoader()
                        .getResourceAsStream(path);
                if (is == null) {
                    LOG.warnf("Corpus file not found on classpath: %s", path);
                    continue;
                }
                try (is) {
                    TemplateNamespace ns = CorpusLoader.loadNamespace(is);
                    registry.register(ns);
                    loaded++;
                }
            } catch (Exception e) {
                LOG.warnf("Failed to load governance corpus '%s': %s",
                        path, e.getMessage());
            }
        }
        LOG.infof("Governance corpus bootstrap: %d namespaces loaded", loaded);
    }
}
```

- [ ] **Step 6: Create GovernanceCorpusRegistryProducer**

Create `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusRegistryProducer.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class GovernanceCorpusRegistryProducer {

    @Produces
    @ApplicationScoped
    public InMemoryTemplateRegistry governanceRegistry() {
        return new InMemoryTemplateRegistry();
    }
}
```

- [ ] **Step 7: Create CdiGovernanceActMatchingService**

Create `runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiGovernanceActMatchingService.java`:

```java
package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiGovernanceActMatchingService extends GovernanceActMatchingService {

    @Inject
    public CdiGovernanceActMatchingService(InMemoryTemplateRegistry registry,
                                            GovernanceActCatalogue catalogue) {
        super(registry, catalogue);
    }

    CdiGovernanceActMatchingService() {
        super(null, null);
    }
}
```

- [ ] **Step 8: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceCorpusBootstrapTest -pl runtime -am`
Expected: all 3 tests pass

- [ ] **Step 9: Commit**

```bash
git add runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java \
        runtime/pom.xml \
        runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrap.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusRegistryProducer.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiGovernanceActMatchingService.java \
        runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceCorpusBootstrapTest.java
git commit -m "feat(#547): corpus bootstrap and CDI wiring for governance matching

Loads 5 governance corpus YAML files from classpath at startup into
an InMemoryTemplateRegistry. CdiGovernanceActMatchingService wraps
the POJO service as an @ApplicationScoped bean. Config gate at
casehub.qhorus.governance.matching.enabled (default true).

Refs #547"
```

## Batch 2: Observer — dispatch-time matching and ledger recording

### Task 3: MessageLedgerEntryRepository.updateTemplateMatch and GovernanceActMatchingObserver

**Files:**
- Modify: `runtime/src/main/java/io/casehub/qhorus/runtime/ledger/MessageLedgerEntryRepository.java` (add updateTemplateMatch method)
- Create: `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserver.java`
- Test: `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserverTest.java`

**Interfaces:**
- Consumes: `GovernanceActMatchingService.match(String, MessageType)` (Task 1), `MessageLedgerEntryRepository.findByMessageId(Long)` (existing), `QhorusConfig.Governance.Matching` (Task 2)
- Produces: `GovernanceActMatchingObserver` CDI bean — discovered by `MessageObserverDispatcher` via `@Any Instance<MessageObserver>`

- [ ] **Step 1: Add updateTemplateMatch to MessageLedgerEntryRepository**

Add method to `runtime/src/main/java/io/casehub/qhorus/runtime/ledger/MessageLedgerEntryRepository.java`:

```java
public void updateTemplateMatch(Long messageId, String namespace,
                                 String name, String fields, Double score) {
    findByMessageId(messageId).ifPresent(entry -> {
        entry.templateNamespace = namespace;
        entry.templateName = name;
        entry.templateFields = fields;
        entry.templateScore = score;
    });
}
```

This leverages JPA dirty tracking — the entry is managed within the persistence context, so setting fields is sufficient. No explicit `em.merge()` needed.

- [ ] **Step 2: Write failing integration test for the observer**

Create `runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserverTest.java`:

```java
package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.channel.ChannelCreateRequest;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.runtime.channel.ChannelService;
import io.casehub.qhorus.runtime.ledger.MessageLedgerEntryRepository;
import io.casehub.qhorus.runtime.message.MessageService;
import io.casehub.qhorus.api.message.MessageDispatch;
import io.casehub.platform.api.identity.ActorType;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class GovernanceActMatchingObserverTest {

    @Inject ChannelService channelService;
    @Inject MessageService messageService;
    @Inject MessageLedgerEntryRepository ledgerRepo;
    @Inject GovernanceActMatchingService matchingService;

    @Test
    void dispatchedCommand_assignmentPattern_recordsTemplateMatch() {
        String channelName = "test-gov-match-" + UUID.randomUUID().toString().substring(0, 8);

        var channelRef = QuarkusTransaction.requiringNew().call(() -> {
            var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
            return ch;
        });

        var result = QuarkusTransaction.requiringNew().call(() ->
                messageService.dispatch(MessageDispatch.builder()
                        .channelId(channelRef.id())
                        .sender("agent-tester")
                        .type(MessageType.COMMAND)
                        .content("assigning security-audit to agent-alpha")
                        .actorType(ActorType.AGENT)
                        .build()));

        // Observer fires post-commit — give it a moment for async processing
        // Then check the ledger entry
        QuarkusTransaction.requiringNew().run(() -> {
            var entry = ledgerRepo.findByMessageId(result.messageId());
            assertTrue(entry.isPresent(), "Ledger entry must exist");
            var e = entry.get();
            assertEquals("governance:task", e.templateNamespace);
            assertEquals("assignment", e.templateName);
            assertNotNull(e.templateFields);
            assertNotNull(e.templateScore);
        });
    }

    @Test
    void dispatchedStatus_noApplicableTemplate_noTemplateMatch() {
        String channelName = "test-gov-nomatch-" + UUID.randomUUID().toString().substring(0, 8);

        var channelRef = QuarkusTransaction.requiringNew().call(() -> {
            var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
            return ch;
        });

        var result = QuarkusTransaction.requiringNew().call(() ->
                messageService.dispatch(MessageDispatch.builder()
                        .channelId(channelRef.id())
                        .sender("agent-tester")
                        .type(MessageType.STATUS)
                        .content("processing step 3 of 5")
                        .actorType(ActorType.AGENT)
                        .build()));

        QuarkusTransaction.requiringNew().run(() -> {
            var entry = ledgerRepo.findByMessageId(result.messageId());
            assertTrue(entry.isPresent(), "Ledger entry must exist");
            var e = entry.get();
            // "processing step 3 of 5" does not match any governance template
            // implicit templates could match STATUS but this content won't match
            assertNull(e.templateNamespace);
        });
    }
}
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActMatchingObserverTest -pl runtime -am`
Expected: compilation failure — `GovernanceActMatchingObserver` does not exist

- [ ] **Step 4: Implement GovernanceActMatchingObserver**

Create `runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserver.java`:

```java
package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.gateway.MessageObserver;
import io.casehub.qhorus.api.gateway.MessageReceivedEvent;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.qhorus.runtime.ledger.MessageLedgerEntryRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

@ApplicationScoped
public class GovernanceActMatchingObserver implements MessageObserver {

    private static final Logger LOG = Logger.getLogger(GovernanceActMatchingObserver.class);

    @Inject
    GovernanceActMatchingService matchingService;

    @Inject
    MessageLedgerEntryRepository ledgerRepo;

    @Inject
    QhorusConfig config;

    @Inject
    ObjectMapper objectMapper;

    @Override
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void onMessage(MessageReceivedEvent event) {
        if (!config.governance().matching().enabled()) return;
        if (event.content() == null || event.messageId() == null) return;

        MessageType type = event.messageType();
        if (type == null) return;

        GovernanceActMatch result = matchingService.match(event.content(), type);

        switch (result) {
            case GovernanceActMatch.Matched m -> recordMatch(event.messageId(), m);
            case GovernanceActMatch.NearMiss n -> {
                if (config.governance().matching().logUnmatched()) {
                    LOG.warnf("Near-miss governance act in channel '%s' type %s: " +
                                    "suggested %s:%s — format: %s",
                            event.channelName(), type, n.namespace(),
                            n.suggestedTemplate(), n.suggestedFormat());
                }
            }
            case GovernanceActMatch.Unmatched u -> {
                if (config.governance().matching().logUnmatched()
                        && hasApplicableTemplates(type)) {
                    LOG.warnf("Unmatched governance act in channel '%s' type %s: %s",
                            event.channelName(), type, truncate(event.content(), 120));
                }
            }
        }
    }

    private void recordMatch(Long messageId, GovernanceActMatch.Matched match) {
        String fieldsJson = null;
        try {
            fieldsJson = objectMapper.writeValueAsString(match.fields());
        } catch (JsonProcessingException e) {
            LOG.warnf("Could not serialise template fields for message %d", messageId);
        }
        ledgerRepo.updateTemplateMatch(messageId,
                match.namespace(), match.templateName(),
                fieldsJson, match.score());
    }

    private boolean hasApplicableTemplates(MessageType type) {
        return !matchingService.resolveNamespaces(type).isEmpty();
    }

    private static String truncate(String s, int maxLen) {
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "...";
    }
}
```

Note: `REQUIRES_NEW` is needed because the observer fires post-commit via `MessageObserverDispatcher.afterCompletion()` — the original transaction is already committed. The update needs its own transaction to write to the DB.

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceActMatchingObserverTest -pl runtime -am`
Expected: both tests pass

- [ ] **Step 6: Run the full test suite to check for regressions**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl runtime -am`
Expected: all tests pass, no regressions

- [ ] **Step 7: Commit**

```bash
git add runtime/src/main/java/io/casehub/qhorus/runtime/ledger/MessageLedgerEntryRepository.java \
        runtime/src/main/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserver.java \
        runtime/src/test/java/io/casehub/qhorus/runtime/governance/GovernanceActMatchingObserverTest.java
git commit -m "feat(#547): governance act matching observer with ledger recording

MessageObserver (LOCAL, REQUIRES_NEW) matches dispatched messages
against the governance corpus and writes template_namespace/name/
fields/score to the existing MessageLedgerEntry columns. Logs
unmatched messages at WARN when the type has applicable templates.

Refs #547"
```

### Task 4: Full build verification and CLAUDE.md update

**Files:**
- Modify: `CLAUDE.md` (add governance matching documentation)

- [ ] **Step 1: Run full project build**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install`
Expected: BUILD SUCCESS — all modules compile and pass

- [ ] **Step 2: Update CLAUDE.md with governance matching documentation**

Add to the `CLAUDE.md` file, in the appropriate section (after the playbook-bridge documentation or in the runtime section), information about the new governance matching infrastructure:

```markdown
- **Governance act matching (#547):** `GovernanceActMatchingObserver` (MessageObserver, LOCAL, `REQUIRES_NEW`) matches dispatched messages against the governance corpus and writes `template_namespace`/`name`/`fields`/`score` to `MessageLedgerEntry`. `GovernanceCorpusBootstrap` loads 5 corpus YAML files from `api/src/main/resources/corpus/governance/` at startup into `InMemoryTemplateRegistry`. `GovernanceActMatchingService` (runtime-core POJO) filters candidates by `GovernanceActTemplate.applicableTypes()` — templates with empty `applicableTypes` (implicit_commitment, implicit_agreement) match all message types. Config: `casehub.qhorus.governance.matching.enabled` (default true), `.log-unmatched` (default true). CDI-free tests: `GovernanceActMatchingServiceTest` (runtime-core). Integration tests: `GovernanceActMatchingObserverTest` (runtime, `QuarkusTransaction.requiringNew()`). Refs #547.
```

- [ ] **Step 3: Commit**

```bash
git add CLAUDE.md
git commit -m "docs(#547): add governance act matching to CLAUDE.md

Refs #547"
```

## References

- [docs/specs/issue-547-variation-corpus-infra/2026-11-30-governance-act-matching-design.md] — design spec this plan implements
- [api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActTemplate.java] — template record with fields and applicableTypes
- [api/src/main/java/io/casehub/qhorus/api/governance/GovernanceActCatalogue.java] — catalogue interface
- [api/src/main/java/io/casehub/qhorus/api/governance/BuiltInGovernanceActs.java] — 11 built-in templates
- [api/src/main/resources/corpus/governance/*.corpus.yaml] — 5 corpus files with 15+ patterns per template
- [runtime-core/src/main/java/io/casehub/qhorus/runtime/governance/DefaultGovernanceActCatalogue.java] — catalogue implementation
- [runtime-core/src/main/java/io/casehub/qhorus/runtime/ledger/CausalGraphService.java] — POJO pattern reference
- [runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCausalGraphService.java] — CDI wrapper pattern
- [runtime/src/main/java/io/casehub/qhorus/runtime/channel/ChannelConfigBootstrap.java] — startup bootstrap pattern
- [runtime/src/main/java/io/casehub/qhorus/runtime/ledger/PeerReviewAutoTrigger.java] — MessageObserver pattern
- [runtime/src/main/java/io/casehub/qhorus/runtime/ledger/MessageLedgerEntryRepository.java:418] — findByMessageId
- [runtime-core/src/main/java/io/casehub/qhorus/runtime/ledger/MessageLedgerEntry.java:117-127] — template match columns
- [platform/template-registry-api CorpusLoader.java] — YAML corpus loading
- [platform/template-registry-api InMemoryTemplateRegistry.java] — regex matching engine
- [GitHub #547] — focal issue
- [GitHub #546] — template match fields in ledger (upstream)
- [GitHub #548, #551, #552] — governance act catalogue and corpus (upstream)

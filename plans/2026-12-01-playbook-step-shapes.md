# Playbook Step Shapes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #559 — playbook step shapes for qhorus MCP tools
**Issue group:** #559

**Goal:** Annotate all 151 `@Tool` methods across 9 `@McpDomain` interfaces with `@GeneratePlugin` to generate first-class named playbook steps that read like a domain DSL.

**Architecture:** Each `@PlatformQuery`/`@PlatformMutation` method gets a `@GeneratePlugin` annotation controlling its step name, description, exclusion status, and primary input. The platform's `McpStepCatalogWiring` (enhanced via casehubio/platform#1033) reads these annotations to generate rich `Definition` objects with typed outputs. 22 diagnostic tools are excluded from the step surface.

**Tech Stack:** Java 21 (on Java 26 JVM), Quarkus 3.32.2, `casehub-mcp-api` (`@GeneratePlugin`), `casehub-platform-yaml-step-runtime` (step catalog), `casehub-platform-yaml-test` (playbook test engine)

## Global Constraints

- All step names use `qhorus.kebab-case` format (e.g. `qhorus.create-channel`)
- `@GeneratePlugin` import: `io.casehub.platform.api.mcp.GeneratePlugin` (available transitively via `casehub-platform-api`)
- Excluded tools get `@GeneratePlugin(exclude = true)` — they remain available via MCP but are hidden from the playbook step catalog
- AgentsApi `register`/`deregister` require explicit `name` overrides to `qhorus.register-agent`/`qhorus.deregister-agent`
- Platform dependency: casehubio/platform#1033 must be implemented first (user is handling this)

---

## Batch 1: Exemplar Domain — CorpusExpansionMcpService

### Task 1: Annotate CorpusExpansionMcpService (9 tools)

**Files:**
- Modify: `graphql/src/main/java/io/casehub/qhorus/graphql/governance/CorpusExpansionMcpService.java`

**Interfaces:**
- Consumes: `@GeneratePlugin` from `io.casehub.platform.api.mcp`
- Produces: 9 annotated methods that generate step names `qhorus.list-unmatched-messages`, `qhorus.suggest-template`, etc.

- [ ] **Step 1: Add `@GeneratePlugin` import**

Add to the imports section of `CorpusExpansionMcpService.java`:

```java
import io.casehub.platform.api.mcp.GeneratePlugin;
```

- [ ] **Step 2: Annotate `listUnmatchedMessages`**

Add `@GeneratePlugin` before `@PlatformQuery`:

```java
@GeneratePlugin(name = "qhorus.list-unmatched-messages",
                description = "Discover unmatched messages from the normative ledger — deduped by content, ordered by frequency")
@PlatformQuery("List unmatched messages from the normative ledger — deduped by content, ordered by frequency")
public List<UnmatchedMessage> listUnmatchedMessages(...)
```

- [ ] **Step 3: Annotate `suggestTemplate`**

```java
@GeneratePlugin(name = "qhorus.suggest-template",
                description = "Suggest which template a message should match — returns matched, near_miss, or new_template",
                subject = "content")
@PlatformQuery("Suggest which template content should match — returns matched, near_miss, or new_template")
public TemplateSuggestion suggestTemplate(...)
```

- [ ] **Step 4: Annotate `validateCandidates`**

```java
@GeneratePlugin(name = "qhorus.validate-candidates",
                description = "Validate all STAGED candidates for a namespace — collision detection + quality check",
                subject = "namespace")
@PlatformQuery("Validate all STAGED candidates for a namespace — collision detection + quality check")
public ValidationReport validateCandidates(...)
```

- [ ] **Step 5: Annotate `stageCandidate`**

```java
@GeneratePlugin(name = "qhorus.stage-candidate",
                description = "Stage a candidate pattern for review",
                subject = "pattern")
@PlatformMutation("Stage a candidate pattern for review. candidateType: PATTERN, TEMPLATE, NAMESPACE")
public CorpusCandidate stageCandidate(...)
```

- [ ] **Step 6: Annotate `listCandidates`**

```java
@GeneratePlugin(name = "qhorus.list-candidates",
                description = "List candidates filtered by status and/or namespace")
@PlatformQuery("List candidates filtered by status and/or namespace")
public List<CorpusCandidate> listCandidates(...)
```

- [ ] **Step 7: Annotate `approveCandidate`**

```java
@GeneratePlugin(name = "qhorus.approve-candidate",
                description = "Approve a single candidate — validates and hot-loads into registry",
                subject = "candidateId")
@PlatformMutation("Approve a single candidate — validates, hot-loads into registry. NAMESPACE requires rationale")
public CorpusCandidate approveCandidate(...)
```

- [ ] **Step 8: Annotate `approveValidated`**

```java
@GeneratePlugin(name = "qhorus.approve-validated",
                description = "Batch-approve all STAGED candidates that pass validation",
                subject = "namespace")
@PlatformMutation("Batch-approve all STAGED candidates for a namespace that pass validation")
public ApprovalResult approveValidated(...)
```

- [ ] **Step 9: Annotate `rejectCandidate`**

```java
@GeneratePlugin(name = "qhorus.reject-candidate",
                description = "Reject a candidate with reason",
                subject = "candidateId")
@PlatformMutation("Reject a candidate with reason")
public CorpusCandidate rejectCandidate(...)
```

- [ ] **Step 10: Annotate `deactivateCandidate`**

```java
@GeneratePlugin(name = "qhorus.deactivate-candidate",
                description = "Deactivate a previously approved candidate — removes from live registry",
                subject = "candidateId")
@PlatformMutation("Deactivate a previously approved candidate — removes from live registry")
public CorpusCandidate deactivateCandidate(...)
```

- [ ] **Step 11: Verify compilation**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl graphql -am`
Expected: BUILD SUCCESS

- [ ] **Step 12: Commit**

```bash
git add graphql/src/main/java/io/casehub/qhorus/graphql/governance/CorpusExpansionMcpService.java
git commit -m "feat(#559): annotate CorpusExpansionMcpService with @GeneratePlugin step shapes

All 9 corpus expansion tools get qhorus.* step names for playbook DSL.

Refs #559"
```

---

## Batch 2: Annotate Remaining 8 Domains

Each task in this batch is independent — they can be executed in parallel via subagents. Each task follows the same pattern established in Batch 1: add `@GeneratePlugin` import, annotate every `@PlatformQuery`/`@PlatformMutation` method, verify compilation.

**Subagent dispatch pattern:** After Batch 1 is validated, dispatch 8 subagents in parallel. Each subagent's prompt includes:
1. The file to modify
2. The complete method inventory table for that domain (from the inventory below)
3. The annotation pattern from Batch 1 as the reference
4. The compilation command
5. The commit command

### Task 2: Annotate ChannelsApi (62 methods, 12 excluded)

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/channels/ChannelsApi.java`

**Method inventory:**

| Method | Step Name | Exclude | Subject |
|---|---|---|---|
| `channels` | `qhorus.channels` | | |
| `channel` | `qhorus.channel` | | `channel` |
| `channelMessages` | `qhorus.channel-messages` | | `channel` |
| `createChannel` | `qhorus.create-channel` | | `name` |
| `deleteChannel` | `qhorus.delete-channel` | | `channel` |
| `pauseChannel` | `qhorus.pause-channel` | | `channel` |
| `resumeChannel` | `qhorus.resume-channel` | | `channel` |
| `clearChannel` | `qhorus.clear-channel` | | `channel` |
| `setChannelRateLimits` | `qhorus.set-channel-rate-limits` | | `channel` |
| `setDeliveryTracking` | `qhorus.set-delivery-tracking` | | `channel` |
| `setChannelWriters` | `qhorus.set-channel-writers` | | `channel` |
| `setChannelAdmins` | `qhorus.set-channel-admins` | | `channel` |
| `setChannelReviewers` | `qhorus.set-channel-reviewers` | | `channel` |
| `setChannelTypeConstraints` | `qhorus.set-channel-type-constraints` | | `channel` |
| `protocols` | `qhorus.protocols` | `exclude` | |
| `channelProtocols` | `qhorus.channel-protocols` | `exclude` | |
| `setChannelProtocols` | `qhorus.set-channel-protocols` | | `channel` |
| `setProtocolParticipants` | `qhorus.set-protocol-participants` | | `channel` |
| `channelEnforcement` | `qhorus.channel-enforcement` | `exclude` | |
| `setEnforcementMode` | `qhorus.set-enforcement-mode` | | `channel` |
| `setEnforcementExclusions` | `qhorus.set-enforcement-exclusions` | | `channel` |
| `channelParticipationPolicy` | `qhorus.channel-participation-policy` | `exclude` | |
| `setParticipationPolicy` | `qhorus.set-participation-policy` | | `channel` |
| `channelPolicyOverrides` | `qhorus.channel-policy-overrides` | `exclude` | |
| `setPolicyOverrides` | `qhorus.set-policy-overrides` | | `channel` |
| `routingConfig` | `qhorus.routing-config` | `exclude` | |
| `routingCandidates` | `qhorus.routing-candidates` | `exclude` | |
| `setRoutingConfig` | `qhorus.set-routing-config` | | `channel` |
| `channelSummary` | `qhorus.channel-summary` | | `channel` |
| `updateChannelSummary` | `qhorus.update-channel-summary` | | `channel` |
| `configureChannelSummary` | `qhorus.configure-channel-summary` | | `channel` |
| `triggerChannelSummaryUpdate` | `qhorus.trigger-channel-summary-update` | | `channel` |
| `projections` | `qhorus.projections` | `exclude` | |
| `projectChannel` | `qhorus.project-channel` | | `channel` |
| `redistributionThreshold` | `qhorus.redistribution-threshold` | `exclude` | |
| `routingCapacityThreshold` | `qhorus.routing-capacity-threshold` | `exclude` | |
| `setRedistributionThreshold` | `qhorus.set-redistribution-threshold` | | `channel` |
| `setRoutingCapacityThreshold` | `qhorus.set-routing-capacity-threshold` | | `channel` |
| `topics` | `qhorus.topics` | | `channel` |
| `resolveTopic` | `qhorus.resolve-topic` | | `channel` |
| `unresolveTopic` | `qhorus.unresolve-topic` | | `channel` |
| `renameTopic` | `qhorus.rename-topic` | | `channel` |
| `mergeTopics` | `qhorus.merge-topics` | | `channel` |
| `moveTopic` | `qhorus.move-topic` | | |
| `members` | `qhorus.members` | | `channel` |
| `unreadCounts` | `qhorus.unread-counts` | | |
| `messageDeliveryStatus` | `qhorus.message-delivery-status` | `exclude` | |
| `joinChannel` | `qhorus.join-channel` | | `channel` |
| `leaveChannel` | `qhorus.leave-channel` | | `channel` |
| `markChannelRead` | `qhorus.mark-channel-read` | | `channel` |
| `space` | `qhorus.space` | | `space` |
| `spaces` | `qhorus.spaces` | | |
| `spaceChannels` | `qhorus.space-channels` | | `space` |
| `createSpace` | `qhorus.create-space` | | `name` |
| `deleteSpace` | `qhorus.delete-space` | | `space` |
| `renameSpace` | `qhorus.rename-space` | | `space` |
| `updateSpaceDescription` | `qhorus.update-space-description` | | `space` |
| `moveSpace` | `qhorus.move-space` | | `space` |
| `moveChannelToSpace` | `qhorus.move-channel-to-space` | | `channel` |
| `backends` | `qhorus.backends` | `exclude` | |
| `registerBackend` | `qhorus.register-backend` | | `channel` |
| `deregisterBackend` | `qhorus.deregister-backend` | | `channel` |
| `forceReleaseChannel` | `qhorus.force-release-channel` | | `channel` |

- [ ] **Step 1: Add `@GeneratePlugin` import, annotate all 62 methods per inventory**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl api -am`
- [ ] **Step 3: Commit** — `git commit -m "feat(#559): annotate ChannelsApi with @GeneratePlugin step shapes (62 methods, 12 excluded) Refs #559"`

### Task 3: Annotate MessagingApi (16 methods, 2 excluded)

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/messaging/MessagingApi.java`

| Method | Step Name | Exclude | Subject |
|---|---|---|---|
| `message` | `qhorus.message` | | `messageId` |
| `replies` | `qhorus.replies` | | `channel` |
| `searchMessages` | `qhorus.search-messages` | | `channel` |
| `reactions` | `qhorus.reactions` | `exclude` | |
| `reactionsBatch` | `qhorus.reactions-batch` | `exclude` | |
| `dispatchMessage` | `qhorus.dispatch-message` | | `channel` |
| `deleteMessage` | `qhorus.delete-message` | | `channel` |
| `react` | `qhorus.react` | | `messageId` |
| `unreact` | `qhorus.unreact` | | `messageId` |
| `respondToApproval` | `qhorus.respond-to-approval` | | `channel` |
| `cancelWait` | `qhorus.cancel-wait` | | `channel` |
| `waitForReply` | `qhorus.wait-for-reply` | | `channel` |
| `requestApproval` | `qhorus.request-approval` | | `channel` |
| `correctMessage` | `qhorus.correct-message` | | `channel` |
| `retractMessage` | `qhorus.retract-message` | | `channel` |
| `eraseMessageContent` | `qhorus.erase-message-content` | | `channel` |

- [ ] **Step 1: Add import, annotate all 16 methods**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl api -am`
- [ ] **Step 3: Commit**

### Task 4: Annotate AgentsApi (7 methods, 2 excluded)

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/agents/AgentsApi.java`

| Method | Step Name | Exclude | Subject |
|---|---|---|---|
| `instances` | `qhorus.instances` | | |
| `instance` | `qhorus.instance` | | `instanceId` |
| `presence` | `qhorus.presence` | `exclude` | |
| `channelPresence` | `qhorus.channel-presence` | `exclude` | |
| `register` | `qhorus.register-agent` | | `instanceId` |
| `deregister` | `qhorus.deregister-agent` | | `instanceId` |
| `setPresence` | `qhorus.set-presence` | | |

**Note:** `register` and `deregister` MUST have explicit `name` overrides — without them, the auto-derived names `qhorus.register` / `qhorus.deregister` are ambiguous.

- [ ] **Step 1: Add import, annotate all 7 methods (explicit names on register/deregister)**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl api -am`
- [ ] **Step 3: Commit**

### Task 5: Annotate AuditApi (13 methods, 2 excluded)

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/audit/AuditApi.java`

| Method | Step Name | Exclude | Subject |
|---|---|---|---|
| `ledgerEntries` | `qhorus.ledger-entries` | | `channel` |
| `obligationChain` | `qhorus.obligation-chain` | | `correlationId` |
| `causalChain` | `qhorus.causal-chain` | | `entryId` |
| `causalGraph` | `qhorus.causal-graph` | | `correlationId` |
| `renderedCausalGraph` | `qhorus.rendered-causal-graph` | `exclude` | |
| `stalledObligations` | `qhorus.stalled-obligations` | | `channel` |
| `obligationStats` | `qhorus.obligation-stats` | | `channel` |
| `telemetrySummary` | `qhorus.telemetry-summary` | `exclude` | |
| `channelTimeline` | `qhorus.channel-timeline` | | `channel` |
| `obligationActivity` | `qhorus.obligation-activity` | | `channel` |
| `attestations` | `qhorus.attestations` | | `entryId` |
| `attest` | `qhorus.attest` | | `entryId` |
| `requestPeerReview` | `qhorus.request-peer-review` | | `entryId` |

- [ ] **Step 1: Add import, annotate all 13 methods**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl api -am`
- [ ] **Step 3: Commit**

### Task 6: Annotate DataApi (11 methods, 2 excluded)

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/data/DataApi.java`

| Method | Step Name | Exclude | Subject |
|---|---|---|---|
| `artefact` | `qhorus.artefact` | | `key` |
| `artefactRefs` | `qhorus.artefact-refs` | `exclude` | |
| `artefacts` | `qhorus.artefacts` | | |
| `isGcEligible` | `qhorus.is-gc-eligible` | `exclude` | |
| `shareArtefact` | `qhorus.share-artefact` | | `key` |
| `beginArtefact` | `qhorus.begin-artefact` | | `key` |
| `appendChunk` | `qhorus.append-chunk` | | `key` |
| `finalizeArtefact` | `qhorus.finalize-artefact` | | `key` |
| `claimArtefact` | `qhorus.claim-artefact` | | `artefactId` |
| `releaseArtefact` | `qhorus.release-artefact` | | `artefactId` |
| `revokeArtefact` | `qhorus.revoke-artefact` | | `artefactId` |

- [ ] **Step 1: Add import, annotate all 11 methods**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl api -am`
- [ ] **Step 3: Commit**

### Task 7: Annotate GovernanceApi (13 methods, 2 excluded)

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/governance/GovernanceApi.java`

| Method | Step Name | Exclude | Subject |
|---|---|---|---|
| `commitments` | `qhorus.commitments` | | `channel` |
| `pendingCommitments` | `qhorus.pending-commitments` | | `channel` |
| `myCommitments` | `qhorus.my-commitments` | | |
| `commitment` | `qhorus.commitment` | | `commitmentId` |
| `watchdogs` | `qhorus.watchdogs` | | `channel` |
| `registerWatchdog` | `qhorus.register-watchdog` | | `channel` |
| `deleteWatchdog` | `qhorus.delete-watchdog` | | `watchdogId` |
| `governanceNamespaces` | `qhorus.governance-namespaces` | | |
| `matchGovernanceAct` | `qhorus.match-governance-act` | | `content` |
| `governanceMatches` | `qhorus.governance-matches` | | `channel` |
| `governanceCorpusStats` | `qhorus.governance-corpus-stats` | `exclude` | |
| `setGovernanceLayers` | `qhorus.set-governance-layers` | | `channel` |
| `getGovernanceLayers` | `qhorus.get-governance-layers` | `exclude` | |

- [ ] **Step 1: Add import, annotate all 13 methods**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl api -am`
- [ ] **Step 3: Commit**

### Task 8: Annotate ComplianceApi (13 methods, 0 excluded)

**Files:**
- Modify: `api/src/main/java/io/casehub/qhorus/api/spi/compliance/ComplianceApi.java`

| Method | Step Name | Subject |
|---|---|---|
| `complianceAttribution` | `qhorus.compliance-attribution` | `channel` |
| `complianceObligations` | `qhorus.compliance-obligations` | `channel` |
| `complianceViolations` | `qhorus.compliance-violations` | `channel` |
| `complianceTrustHistory` | `qhorus.compliance-trust-history` | `channel` |
| `complianceProvenance` | `qhorus.compliance-provenance` | `channel` |
| `complianceReports` | `qhorus.compliance-reports` | |
| `complianceJudgmentAttribution` | `qhorus.compliance-judgment-attribution` | `channel` |
| `complianceJudgmentFulfillment` | `qhorus.compliance-judgment-fulfillment` | `channel` |
| `compliancePropertyVerification` | `qhorus.compliance-property-verification` | `channel` |
| `createComplianceSchedule` | `qhorus.create-compliance-schedule` | |
| `updateComplianceSchedule` | `qhorus.update-compliance-schedule` | `scheduleId` |
| `deleteComplianceSchedule` | `qhorus.delete-compliance-schedule` | `scheduleId` |
| `deleteComplianceReport` | `qhorus.delete-compliance-report` | `reportId` |

- [ ] **Step 1: Add import, annotate all 13 methods**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl api -am`
- [ ] **Step 3: Commit**

### Task 9: Annotate MeshApi (7 methods, 0 excluded)

**Files:**
- Modify: `mesh/src/main/java/io/casehub/qhorus/mesh/MeshApi.java`

| Method | Step Name | Subject |
|---|---|---|
| `meshRegister` | `qhorus.mesh-register` | `instanceId` |
| `meshDeregister` | `qhorus.mesh-deregister` | `instanceId` |
| `meshSendMessage` | `qhorus.mesh-send-message` | `channel` |
| `meshCheckMessages` | `qhorus.mesh-check-messages` | `instanceId` |
| `meshCreateChannel` | `qhorus.mesh-create-channel` | `name` |
| `meshListChannels` | `qhorus.mesh-list-channels` | |
| `meshDiscoverPeers` | `qhorus.mesh-discover-peers` | |

- [ ] **Step 1: Add import, annotate all 7 methods**
- [ ] **Step 2: Verify compilation** — `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl mesh -am`
- [ ] **Step 3: Commit**

---

## Batch 3: Playbook Test Module

### Task 10: Create playbook-steps example module

**Files:**
- Create: `examples/playbook-steps/pom.xml`
- Create: `examples/playbook-steps/src/test/java/io/casehub/qhorus/examples/playbook/PlaybookStepShapeTest.java`
- Create: `examples/playbook-steps/src/test/resources/application.properties`
- Create: `examples/playbook-steps/src/test/resources/import-qhorus-test.sql`
- Create: `examples/playbook-steps/src/test/resources/playbooks/corpus-expansion-pipeline.playbook.yaml`
- Create: `examples/playbook-steps/src/test/resources/playbooks/channel-governance-setup.playbook.yaml`
- Modify: `examples/pom.xml` — add `<module>playbook-steps</module>`

**Interfaces:**
- Consumes: All `@GeneratePlugin`-annotated methods from Batch 1 + 2
- Produces: CI-runnable tests proving step shapes resolve, compile, and pipe correctly

- [ ] **Step 1: Create `examples/playbook-steps/pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-qhorus-examples</artifactId>
    <version>0.4-SNAPSHOT</version>
  </parent>

  <artifactId>casehub-qhorus-example-playbook-steps</artifactId>
  <name>CaseHub Qhorus :: Examples :: Playbook Steps</name>
  <description>
    Runnable playbook tests proving @GeneratePlugin step shapes resolve,
    compile, and pipe correctly. No LLM required — runs in CI.
  </description>

  <dependencies>
    <dependency>
      <groupId>io.casehub</groupId>
      <artifactId>casehub-qhorus</artifactId>
      <version>${project.version}</version>
    </dependency>
    <dependency>
      <groupId>io.casehub</groupId>
      <artifactId>casehub-qhorus-testing</artifactId>
      <version>${project.version}</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>io.casehub</groupId>
      <artifactId>casehub-qhorus-persistence-memory</artifactId>
      <version>${project.version}</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>io.casehub</groupId>
      <artifactId>casehub-platform-yaml-step-runtime</artifactId>
      <version>${casehub.version}</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>io.quarkus</groupId>
      <artifactId>quarkus-jdbc-h2</artifactId>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>io.quarkus</groupId>
      <artifactId>quarkus-junit</artifactId>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.assertj</groupId>
      <artifactId>assertj-core</artifactId>
      <scope>test</scope>
    </dependency>
  </dependencies>
</project>
```

- [ ] **Step 2: Add module to `examples/pom.xml`**

Add `<module>playbook-steps</module>` to the `<modules>` section.

- [ ] **Step 3: Create test application.properties**

Create `examples/playbook-steps/src/test/resources/application.properties`:

```properties
quarkus.datasource.db-kind=h2
quarkus.datasource.jdbc.url=jdbc:h2:mem:playbook-steps;DB_CLOSE_DELAY=-1
quarkus.datasource.username=sa
quarkus.datasource.password=
quarkus.hibernate-orm.database.generation=drop-and-create

quarkus.datasource.qhorus.db-kind=h2
quarkus.datasource.qhorus.jdbc.url=jdbc:h2:mem:playbook-steps-qhorus;DB_CLOSE_DELAY=-1
quarkus.datasource.qhorus.username=sa
quarkus.datasource.qhorus.password=
quarkus.datasource.qhorus.reactive=false
quarkus.hibernate-orm.qhorus.database.generation=drop-and-create

casehub.ledger.enabled=true
quarkus.hibernate-orm.qhorus.sql-load-script=import-qhorus-test.sql

quarkus.http.test-port=0
casehub.qhorus.delivery.enabled=false
```

- [ ] **Step 4: Create import-qhorus-test.sql**

Create `examples/playbook-steps/src/test/resources/import-qhorus-test.sql`:

```sql
CREATE TABLE IF NOT EXISTS ledger_subject_sequence (
    subject_id VARCHAR(255) NOT NULL,
    next_sequence BIGINT NOT NULL DEFAULT 1,
    PRIMARY KEY (subject_id)
);
```

- [ ] **Step 5: Write `PlaybookStepShapeTest`**

Create `examples/playbook-steps/src/test/java/io/casehub/qhorus/examples/playbook/PlaybookStepShapeTest.java`:

```java
package io.casehub.qhorus.examples.playbook;

import io.casehub.yaml.plugin.api.PluginRegistry;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
class PlaybookStepShapeTest {

    @Inject
    PluginRegistry pluginRegistry;

    @Test
    void corpusExpansionStepsRegistered() {
        assertThat(pluginRegistry.resolve("qhorus.list-unmatched-messages")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.suggest-template")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.stage-candidate")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.validate-candidates")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.approve-candidate")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.approve-validated")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.reject-candidate")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.deactivate-candidate")).isPresent();
    }

    @Test
    void channelStepsRegistered() {
        assertThat(pluginRegistry.resolve("qhorus.create-channel")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.dispatch-message")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.register-watchdog")).isPresent();
    }

    @Test
    void excludedToolsNotRegistered() {
        assertThat(pluginRegistry.resolve("qhorus.routing-candidates")).isEmpty();
        assertThat(pluginRegistry.resolve("qhorus.channel-enforcement")).isEmpty();
        assertThat(pluginRegistry.resolve("qhorus.backends")).isEmpty();
    }

    @Test
    void agentStepsHaveExplicitNames() {
        assertThat(pluginRegistry.resolve("qhorus.register-agent")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.deregister-agent")).isPresent();
        assertThat(pluginRegistry.resolve("qhorus.register")).isEmpty();
    }
}
```

- [ ] **Step 6: Run tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl examples/playbook-steps -am`
Expected: Tests pass once platform platform#1033 enhancement is in place. If the platform enhancement is not yet merged, tests will fail on `pluginRegistry.resolve()` returning null — that's expected and validates the dependency chain.

- [ ] **Step 7: Commit**

```bash
git add examples/playbook-steps/ examples/pom.xml
git commit -m "feat(#559): add playbook-steps example module with step shape tests

Proves @GeneratePlugin annotations produce named steps in the
PluginRegistry. Tests excluded tools, explicit name overrides,
and key pipeline step resolution.

Refs #559"
```

- [ ] **Step 8: Full build verification**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install`
Expected: BUILD SUCCESS (all modules compile, tests pass)

---

## References

- [2026-12-01-playbook-step-shapes-design.md] — design spec this plan implements
- `McpStepCatalogWiring.java:87-99` — current buildDeclaration() method
- `GeneratePlugin.java` — annotation definition in platform mcp-api
- `CorpusExpansionMcpService.java` — exemplar domain (9 tools)
- `ChannelsApi.java` — largest domain (62 tools)
- casehubio/platform#1033 — platform McpStepCatalogWiring enhancement (dependency)
- casehubio/qhorus#559 — focal issue

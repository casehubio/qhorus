# Variation Corpus for Governance Templates — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #552 — variation corpus for initial governance templates
**Issue group:** #552

**Goal:** Write YAML corpus files with natural language variations for all 11 governance act templates, following the platform `CorpusLoader` format so they're immediately loadable by the existing matching infrastructure.

**Architecture:** YAML corpus files at `api/src/main/resources/corpus/governance/` — one file per namespace (4 files: review, task, escalation, negotiation, implicit). Each file defines patterns with `${variable}` placeholders and variable constraints, loadable by `CorpusLoader.loadDirectory()`. A unit test in `api/` verifies all corpus files parse without errors.

**Tech Stack:** YAML, platform `CorpusLoader` / `TemplateNamespace`

## Global Constraints

- Follow platform corpus YAML format exactly: `namespace`, `language`, `templates` with `patterns` and `variables`
- Use `${field}` syntax for variable substitution (not `{field}`)
- 15-25 patterns per template — enough for coverage, not so many that quality suffers
- Patterns should include both formal and informal variations
- Required fields must appear in most patterns; optional fields in a subset
- No LLM-based CI tests in this issue — that's #547

---

## Batch 1: Corpus files and validation test

### Task 1: Write corpus YAML files for all 11 governance templates

**Files:**
- Create: `api/src/main/resources/corpus/governance/review.corpus.yaml` (vote, approval, review_request, rejection)
- Create: `api/src/main/resources/corpus/governance/task.corpus.yaml` (assignment, completion_report, delegation)
- Create: `api/src/main/resources/corpus/governance/escalation.corpus.yaml` (escalation)
- Create: `api/src/main/resources/corpus/governance/negotiation.corpus.yaml` (proposal)
- Create: `api/src/main/resources/corpus/governance/implicit.corpus.yaml` (implicit_commitment, implicit_agreement)

**Interfaces:**
- Produces: YAML files loadable by `CorpusLoader.loadNamespace()` from `casehub-platform-template-registry-api`

- [ ] **Step 1: Create `review.corpus.yaml`**

```yaml
namespace: governance:review
language: en
templates:
  vote:
    patterns:
      - "I vote to ${decision} ${subject}"
      - "voting ${decision} on ${subject}"
      - "my vote is ${decision}"
      - "${decision} — ${rationale}"
      - "I vote ${decision} because ${rationale}"
      - "voting to ${decision} ${subject} because ${rationale}"
      - "${subject} looks good, ${decision}"
      - "after reviewing ${subject}, I vote ${decision}"
      - "${decision}"
      - "I'm voting ${decision} on this"
      - "cast my vote: ${decision}"
      - "vote: ${decision} for ${subject}"
      - "${decision} on ${subject}, ${rationale}"
      - "my position is ${decision} — ${rationale}"
      - "I ${decision} ${subject}"
    variables:
      decision:
        type: string
      subject:
        type: string
        required: false
      rationale:
        type: string
        required: false
  approval:
    patterns:
      - "I approve ${item}"
      - "approved"
      - "${item} is approved"
      - "approving ${item} — ${reason}"
      - "I approve ${item} because ${reason}"
      - "approved with conditions: ${conditions}"
      - "${item} approved, subject to ${conditions}"
      - "I approve ${item} conditionally — ${conditions}"
      - "approval granted for ${item}"
      - "giving my approval on ${item}"
      - "${item} gets my approval — ${reason}"
      - "approve — ${reason}"
      - "approved, ${reason}"
      - "I'm approving ${item} with the condition that ${conditions}"
      - "this has my approval"
    variables:
      item:
        type: string
      reason:
        type: string
        required: false
      conditions:
        type: string
        required: false
  review_request:
    patterns:
      - "please review ${artifact}"
      - "requesting review of ${artifact}"
      - "can you review ${artifact} focusing on ${scope}"
      - "review needed for ${artifact}"
      - "I'd like a review of ${artifact} — ${scope}"
      - "please take a look at ${artifact}, specifically ${scope}"
      - "review ${artifact} against ${criteria}"
      - "need a review of ${artifact} with criteria: ${criteria}"
      - "requesting review: ${artifact}, scope ${scope}"
      - "${artifact} needs review"
      - "can someone review ${artifact}"
      - "review request: ${artifact}"
      - "please review ${artifact}, checking ${criteria}"
      - "I need ${artifact} reviewed for ${scope}"
      - "${artifact} is ready for review"
    variables:
      artifact:
        type: string
      scope:
        type: string
      criteria:
        type: string
        required: false
  rejection:
    patterns:
      - "I reject this — ${reason}"
      - "rejected: ${reason}"
      - "declining — ${reason}"
      - "I cannot approve this because ${reason}"
      - "rejected, consider ${alternative_suggested} instead"
      - "this doesn't meet the bar — ${reason}"
      - "rejecting within ${scope}: ${reason}"
      - "no — ${reason}"
      - "I'm rejecting this, ${reason}"
      - "not approved: ${reason}"
      - "rejected — suggest ${alternative_suggested}"
      - "${reason}, so I'm declining"
      - "decline — ${reason}. Alternative: ${alternative_suggested}"
      - "this needs more work: ${reason}"
      - "rejecting ${scope} because ${reason}"
    variables:
      reason:
        type: string
      alternative_suggested:
        type: string
        required: false
      scope:
        type: string
        required: false
```

- [ ] **Step 2: Create `task.corpus.yaml`**

```yaml
namespace: governance:task
language: en
templates:
  assignment:
    patterns:
      - "${assignee}, please handle ${task}"
      - "assigning ${task} to ${assignee}"
      - "${task} is assigned to ${assignee}, due ${deadline}"
      - "I'm assigning ${task} to ${assignee}"
      - "${assignee} will take on ${task}"
      - "assigning ${task}, deadline ${deadline}"
      - "${assignee}, you're on ${task}"
      - "task assigned: ${task} → ${assignee}"
      - "${task} goes to ${assignee}"
      - "please take ${task}, target ${deadline}"
      - "${assignee} owns ${task} from now"
      - "assigning: ${task} to ${assignee} by ${deadline}"
      - "${task} — ${assignee}, please pick this up"
      - "I need ${assignee} to handle ${task}"
      - "${assignee}, ${task} is yours"
    variables:
      task:
        type: string
      assignee:
        type: string
        required: false
      deadline:
        type: string
        required: false
  completion_report:
    patterns:
      - "${task} is complete — ${outcome}"
      - "completed ${task}: ${outcome}"
      - "done with ${task}, result: ${outcome}"
      - "${task} finished — ${outcome}. Evidence: ${evidence}"
      - "reporting completion of ${task}: ${outcome}"
      - "${task} is done — ${outcome}"
      - "task complete: ${task}. ${outcome}"
      - "finished ${task}, outcome: ${outcome}"
      - "${task} completed successfully — ${outcome}"
      - "completion report for ${task}: ${outcome}, ${evidence}"
      - "done — ${task} resulted in ${outcome}"
      - "${task}: completed. ${outcome}"
      - "reporting: ${task} done with ${outcome}"
      - "${outcome} — ${task} is now complete"
      - "${task} wrapped up: ${outcome}"
    variables:
      task:
        type: string
      outcome:
        type: string
      evidence:
        type: string
        required: false
  delegation:
    patterns:
      - "handing ${task} to ${delegate}"
      - "delegating ${task} to ${delegate}"
      - "${delegate}, taking over ${task} — ${context}"
      - "I'm delegating ${task} to ${delegate}"
      - "passing ${task} to ${delegate}, constraints: ${constraints}"
      - "${task} is now ${delegate}'s responsibility"
      - "handoff: ${task} → ${delegate}"
      - "delegating ${task} — ${context}"
      - "${delegate} will take over ${task}"
      - "handing off ${task} to ${delegate} with context: ${context}"
      - "${task} delegated to ${delegate}, ${constraints}"
      - "transferring ${task} to ${delegate}"
      - "${delegate}, please take ${task}. Context: ${context}"
      - "delegation: ${task} to ${delegate}"
      - "handing over ${task} — ${delegate} picks up from here"
    variables:
      task:
        type: string
      delegate:
        type: string
      context:
        type: string
        required: false
      constraints:
        type: string
        required: false
```

- [ ] **Step 3: Create `escalation.corpus.yaml`**

```yaml
namespace: governance:escalation
language: en
templates:
  escalation:
    patterns:
      - "escalating ${issue} to ${level}"
      - "this needs escalation: ${issue}"
      - "escalating — ${issue}, ${reason}"
      - "raising ${issue} to ${level} because ${reason}"
      - "${issue} requires escalation to ${level}"
      - "escalation: ${issue} → ${level}"
      - "I'm escalating ${issue} — ${reason}"
      - "this needs to go to ${level}: ${issue}"
      - "escalating ${issue}, reason: ${reason}"
      - "${issue} is beyond my scope, escalating to ${level}"
      - "need ${level} involvement on ${issue}"
      - "escalation required: ${issue}"
      - "bumping ${issue} up to ${level} — ${reason}"
      - "${issue} escalated — ${reason}"
      - "flagging ${issue} for ${level} review"
    variables:
      issue:
        type: string
      level:
        type: string
      reason:
        type: string
        required: false
```

- [ ] **Step 4: Create `negotiation.corpus.yaml`**

```yaml
namespace: governance:negotiation
language: en
templates:
  proposal:
    patterns:
      - "I propose we ${action}"
      - "proposing: ${action} — ${justification}"
      - "proposal: ${action}"
      - "I suggest we ${action} because ${justification}"
      - "proposing ${action}, deadline ${deadline}"
      - "here's my proposal: ${action}. ${justification}"
      - "I'd like to propose ${action}"
      - "proposal: ${action}. Alternatives: ${alternatives}"
      - "suggesting we ${action} — ${justification}"
      - "${action} — that's my proposal"
      - "I propose ${action}, or alternatively ${alternatives}"
      - "proposing we ${action} by ${deadline}"
      - "my proposal: ${action}. Rationale: ${justification}"
      - "I think we should ${action} because ${justification}"
      - "proposal for consideration: ${action}"
    variables:
      action:
        type: string
      justification:
        type: string
      deadline:
        type: string
        required: false
      alternatives:
        type: string
        required: false
```

- [ ] **Step 5: Create `implicit.corpus.yaml`**

```yaml
namespace: governance:implicit
language: en
templates:
  implicit_commitment:
    patterns:
      - "I'll handle ${action}"
      - "I'll take care of ${action}"
      - "I will ${action} by ${deadline}"
      - "I can do ${action}"
      - "I'll get ${action} done"
      - "leave ${action} to me"
      - "I'm on it — ${action}"
      - "I'll ${action} for ${subject}"
      - "I will ${action}"
      - "I'll make sure ${action} happens"
      - "count on me for ${action}"
      - "I'll handle ${action} by ${deadline}"
      - "${action} — I've got this"
      - "I'll take ${action}"
      - "will do ${action}"
    variables:
      action:
        type: string
      deadline:
        type: string
        required: false
      subject:
        type: string
        required: false
  implicit_agreement:
    patterns:
      - "agreed on ${topic}"
      - "sounds good — ${topic}"
      - "I agree with ${topic}"
      - "yes, ${topic} works"
      - "agreed — ${topic} within ${scope}"
      - "that works for me — ${topic}"
      - "${topic} is fine"
      - "I'm on board with ${topic}"
      - "agreed, ${topic}"
      - "makes sense — ${topic}"
      - "consensus on ${topic}"
      - "we're aligned on ${topic}"
      - "${topic} — agreed"
      - "I concur on ${topic}"
      - "agreement reached: ${topic}"
    variables:
      topic:
        type: string
      scope:
        type: string
        required: false
```

- [ ] **Step 6: Commit corpus files**

```bash
git add api/src/main/resources/corpus/governance/
git commit -m "feat(#552): variation corpus for all 11 governance act templates

Refs #552"
```

### Task 2: Validation test — corpus files parse correctly via CorpusLoader

**Files:**
- Create: `api/src/test/java/io/casehub/qhorus/api/governance/GovernanceCorpusValidationTest.java`

**Interfaces:**
- Consumes: Corpus YAML files from Task 1
- Consumes: `CorpusLoader.loadDirectory()` from `casehub-platform-template-registry-api`

- [ ] **Step 1: Check api pom.xml for template-registry-api dependency**

Verify `casehub-platform-template-registry-api` is available as a test dependency. If not, add it.

- [ ] **Step 2: Write validation test**

```java
package io.casehub.qhorus.api.governance;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.casehub.template.registry.CorpusLoader;
import io.casehub.template.registry.TemplateNamespace;

class GovernanceCorpusValidationTest {

    private static final Path CORPUS_DIR = Path.of("src/main/resources/corpus/governance");

    @Test
    void allCorpusFilesParse() {
        List<TemplateNamespace> namespaces = CorpusLoader.loadDirectory(CORPUS_DIR);
        assertEquals(5, namespaces.size());
    }

    @Test
    void reviewNamespace_containsFourTemplates() {
        var ns = loadNamespace("review");
        assertEquals("governance:review", ns.name());
        assertEquals(4, ns.templates().size());
        assertTrue(ns.templates().containsKey("vote"));
        assertTrue(ns.templates().containsKey("approval"));
        assertTrue(ns.templates().containsKey("review_request"));
        assertTrue(ns.templates().containsKey("rejection"));
    }

    @Test
    void taskNamespace_containsThreeTemplates() {
        var ns = loadNamespace("task");
        assertEquals("governance:task", ns.name());
        assertEquals(3, ns.templates().size());
        assertTrue(ns.templates().containsKey("assignment"));
        assertTrue(ns.templates().containsKey("completion_report"));
        assertTrue(ns.templates().containsKey("delegation"));
    }

    @Test
    void escalationNamespace_containsOneTemplate() {
        var ns = loadNamespace("escalation");
        assertEquals("governance:escalation", ns.name());
        assertEquals(1, ns.templates().size());
    }

    @Test
    void negotiationNamespace_containsOneTemplate() {
        var ns = loadNamespace("negotiation");
        assertEquals("governance:negotiation", ns.name());
        assertEquals(1, ns.templates().size());
    }

    @Test
    void implicitNamespace_containsTwoTemplates() {
        var ns = loadNamespace("implicit");
        assertEquals("governance:implicit", ns.name());
        assertEquals(2, ns.templates().size());
        assertTrue(ns.templates().containsKey("implicit_commitment"));
        assertTrue(ns.templates().containsKey("implicit_agreement"));
    }

    @Test
    void eachTemplateHasAtLeast15Patterns() {
        List<TemplateNamespace> namespaces = CorpusLoader.loadDirectory(CORPUS_DIR);
        for (var ns : namespaces) {
            for (var entry : ns.templates().entrySet()) {
                assertTrue(entry.getValue().patterns().size() >= 15,
                        ns.name() + ":" + entry.getKey()
                        + " has only " + entry.getValue().patterns().size() + " patterns");
            }
        }
    }

    private TemplateNamespace loadNamespace(String name) {
        return CorpusLoader.loadNamespace(
                CORPUS_DIR.resolve(name + ".corpus.yaml"));
    }
}
```

- [ ] **Step 3: Run test to verify it fails (corpus files not yet on classpath or dep missing)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceCorpusValidationTest -pl api`

- [ ] **Step 4: Add `casehub-platform-template-registry-api` test dependency if needed**

In `api/pom.xml`, add under `<dependencies>`:
```xml
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-platform-template-registry-api</artifactId>
    <scope>test</scope>
</dependency>
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -Dtest=GovernanceCorpusValidationTest -pl api`
Expected: ALL PASS

- [ ] **Step 6: Run full api test suite**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl api`
Expected: ALL PASS

- [ ] **Step 7: Commit**

```bash
git add api/src/test/java/io/casehub/qhorus/api/governance/GovernanceCorpusValidationTest.java \
       api/pom.xml
git commit -m "test(#552): corpus validation — all files parse, 15+ patterns per template

Refs #552"
```

## References

- [CorpusLoader.java] — platform YAML corpus parser
- [greetings.corpus.yaml] — platform corpus format example
- [GovernanceActTemplate.java] — template field definitions
- [BuiltInGovernanceActs.java] — 11 built-in templates
- [GitHub #552] — focal issue
- [GitHub #548] — governance act catalogue (upstream)
- [GitHub #547] — full variation corpus strategy (downstream)

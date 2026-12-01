# Playbook Step Shapes for Qhorus MCP Tools

**Issue:** casehubio/qhorus#559
**Date:** 2026-12-01
**Status:** Draft

## Problem

Qhorus has 9 `@McpDomain` interfaces with ~147 tools. The platform's `McpStepCatalogWiring` auto-wires all of them into the playbook step catalog, but the generated step shapes are flat — generic `mcp-call domain_operation:` entries with no declared outputs, no domain grouping, and no pipeline composability. Playbook authors must know the raw tool names and manually thread return values between steps.

## Goal

Annotate all 147 tools with `@GeneratePlugin` to produce first-class named step types that read like a domain DSL. A channel governance setup playbook should read:

```yaml
- qhorus.create-channel:
    name: ops-coordination
    semantic: APPEND
    protocols: [REQUEST_RESPONSE, TASK_COMPLETION]
  capture: channel

- qhorus.set-enforcement-mode:
    channel: ${channel.id}
    mode: BLOCKING

- qhorus.register-watchdog:
    channel: ${channel.id}
    condition_type: OBLIGATION_FAN_OUT
    threshold_count: 5
```

Not:

```yaml
- mcp-call qhorus/channels_createChannel:
    params: { name: ops-coordination, semantic: APPEND, protocols: REQUEST_RESPONSE,TASK_COMPLETION }
- mcp-call qhorus/channels_setEnforcementMode:
    params: { channel: "...", mode: BLOCKING }
```

## Architecture

### Platform dependency — casehubio/platform#1033

`McpStepCatalogWiring` in `yaml-step-runtime` needs three enhancements before qhorus can use `@GeneratePlugin` for step shapes:

1. **Read `@GeneratePlugin`** — when present on a method, use its attributes for step name, description, and exclusion.
2. **Return type reflection** — inspect `Method.getReturnType()` to auto-generate output `Parameter` maps (record components → named outputs, `List<T>` → array output, primitives → scalar output).
3. **Naming convention** — when `@GeneratePlugin` is present without an explicit `name`, derive `prefix.kebab-case-operation` from the domain and method names.

### Annotation strategy

Every `@Tool` method across all 9 `@McpDomain` interfaces gets a `@GeneratePlugin` annotation. The annotation controls:

| Attribute | Usage |
|---|---|
| `name` | Step name override. Default: derived from domain + method name |
| `description` | Step description override. Default: from `@PlatformQuery`/`@PlatformMutation` value |
| `exclude` | `true` to omit from the playbook step catalog |
| `subject` | Primary input key (the value that can be passed inline) |
| `optionalParams` | Parameters to mark optional in the step schema |

### Step naming convention

All qhorus steps use the `qhorus.` prefix with kebab-case operation names:

| Java method | Step name |
|---|---|
| `ChannelsApi.createChannel()` | `qhorus.create-channel` |
| `MessagingApi.dispatchMessage()` | `qhorus.dispatch-message` |
| `GovernanceApi.registerWatchdog()` | `qhorus.register-watchdog` |
| `DataApi.shareArtefact()` | `qhorus.share-artefact` |
| `AuditApi.causalGraph()` | `qhorus.causal-graph` |
| `ComplianceApi.complianceObligations()` | `qhorus.compliance-obligations` |
| `AgentsApi.register()` | `qhorus.register-agent` |

Name collisions across domains (e.g. two domains both having a `list` method) are resolved by explicit `name` overrides in `@GeneratePlugin`.

### Output schemas

Return types are reflected to generate output `Parameter` maps:

| Return type | Generated outputs |
|---|---|
| `CorpusCandidate` (record) | `{id: STRING, namespace: STRING, templateName: STRING, ...}` |
| `List<CorpusCandidate>` | `{items: ARRAY}` |
| `ValidationReport` (record) | `{namespace: STRING, passCount: INTEGER, failCount: INTEGER, ...}` |
| `String` | `{result: STRING}` |
| `void` | `{}` |

This enables piping between steps:

```yaml
- qhorus.list-unmatched-messages:
    limit: 10
  capture: unmatched

- foreach: ${unmatched.items}
  as: msg
  do:
    - qhorus.suggest-template:
        content: ${msg.content}
      capture: suggestion
    - if: ${suggestion.outcome == 'new_template'}
      then:
        - qhorus.stage-candidate:
            namespace: ${suggestion.namespace}
            template_name: ${suggestion.templateName}
            pattern: ${msg.content}
            candidate_type: PATTERN
```

### Exclusions

Diagnostic and introspection tools that are useful for ad-hoc MCP queries but clutter the step catalog get `@GeneratePlugin(exclude = true)`:

- `getRoutingCandidates` — routing diagnostics
- `getChannelEnforcement` — enforcement config query
- `getRoutingConfig` — routing config query
- `getGovernanceLayers` — governance layer query
- `channelPolicyOverrides` — policy override query
- `backends` — gateway backend listing

Roughly 10-15 tools expected to be excluded. The exact list is determined during annotation by applying the heuristic: "would a playbook author ever use this in a pipeline, or is it only useful for debugging?"

### Runnable playbook tests

A new test module or test resources directory holds playbook YAML files that compile and execute against H2:

```
examples/playbook-steps/
├── pom.xml
└── src/test/
    ├── java/.../PlaybookStepShapeTest.java
    └── resources/playbooks/
        ├── corpus-expansion-pipeline.playbook.yaml
        ├── channel-governance-setup.playbook.yaml
        └── commitment-lifecycle.playbook.yaml
```

Each playbook is a CI-runnable test that proves:
1. The step names resolve in the catalog
2. Input parameters are validated
3. Output piping works between steps
4. The YAML is readable as domain DSL

## Domains and pipeline chains

### CorpusExpansionMcpService (9 tools)

**Pipeline:** discover → suggest → stage → validate → approve

```yaml
# Corpus expansion pipeline
- qhorus.list-unmatched-messages:
    limit: 50
  capture: unmatched

- foreach: ${unmatched.items}
  as: msg
  do:
    - qhorus.suggest-template:
        content: ${msg.content}
        message_type: ${msg.messageType}
      capture: suggestion

    - if: ${suggestion.outcome == 'new_template'}
      then:
        - qhorus.stage-candidate:
            namespace: ${suggestion.namespace}
            template_name: ${suggestion.templateName}
            pattern: ${msg.content}
            candidate_type: PATTERN

- qhorus.validate-candidates:
    namespace: governance:implicit
  capture: validation

- if: ${validation.failCount == 0}
  then:
    - qhorus.approve-validated:
        namespace: governance:implicit
```

### ChannelsApi (56 tools)

**Chain 1 — Channel setup:** create → configure protocols → set enforcement → set writers → register watchdog

```yaml
- qhorus.create-channel:
    name: incident-response
    semantic: APPEND
    protocols: [REQUEST_RESPONSE, TASK_COMPLETION]
    enforcement_mode: BLOCKING
  capture: channel

- qhorus.set-channel-writers:
    channel: ${channel.id}
    allowed_writers: [agent-coordinator, agent-responder]

- qhorus.register-watchdog:
    channel: ${channel.id}
    condition_type: OBLIGATION_FAN_OUT
    threshold_count: 3
    action: ALERT
```

**Chain 2 — Space organization:** create space → move channels → configure

```yaml
- qhorus.create-space:
    name: Operations
  capture: space

- qhorus.move-channel-to-space:
    channel: incident-response
    space_id: ${space.id}
```

**Chain 3 — Topic lifecycle:** list → resolve → merge

**Chain 4 — Membership:** join → mark read → leave

### MessagingApi (16 tools)

**Chain 1 — Request/response:** dispatch → wait → handle

```yaml
- qhorus.dispatch-message:
    channel: incident-response
    sender: coordinator
    type: COMMAND
    content: "Investigate alert #42"
    target: agent-responder
  capture: dispatch

- qhorus.wait-for-reply:
    channel: incident-response
    correlation_id: ${dispatch.correlationId}
    timeout_seconds: 300
  capture: reply
```

**Chain 2 — Approval flow:** request → respond

### GovernanceApi (15 tools)

**Chain 1 — Watchdog setup:** register → list → delete

**Chain 2 — Commitment monitoring:** pending → stalled → stats

**Chain 3 — Governance corpus:** namespaces → match → matches

### AuditApi (13 tools)

**Chain 1 — Investigation:** ledger entries → causal chain/graph → obligation chain

**Chain 2 — Peer review:** attest → list attestations → request peer review

### DataApi (11 tools)

**Chain 1 — Chunked upload:** begin artefact → append chunk → finalize

**Chain 2 — Lifecycle:** share → claim → release → revoke

### ComplianceApi (13 tools)

**Chain 1 — Report generation:** obligations → violations → attribution → provenance

**Chain 2 — Scheduled reports:** create schedule → update → list → delete

### AgentsApi (7 tools)

**Chain:** register → set presence → instances → deregister

### MeshApi (7 tools)

**Chain:** register → create channel → send message → check messages → deregister

## Execution strategy

1. **Platform first** — implement casehubio/platform#1033 (McpStepCatalogWiring enhancement)
2. **Exemplar domain** — annotate CorpusExpansionMcpService (9 tools) manually, validate the generated YAML looks right
3. **Parallel subagents** — dispatch one subagent per remaining domain (8 domains) to annotate all tools following the established pattern
4. **Playbook tests** — write runnable playbook tests for the 3 key pipelines
5. **Exclusion pass** — review all tools and mark diagnostic ones with `exclude = true`

## References

- `McpStepCatalogWiring.java` — current MCP → step catalog bridge
- `McpToolSource.java` — step registration from MCP operations
- `@GeneratePlugin` — `mcp-api/src/main/java/io/casehub/platform/api/mcp/GeneratePlugin.java`
- `Declaration.java` — step shape model in `yaml-core`
- `Definition.java` — full plugin definition in `yaml-plugin-api`
- `OperationDescriptor.java` — MCP operation metadata
- casehubio/platform#1033 — platform enhancement issue
- Platform playbook catalog — `platform/playbooks/src/main/playbooks/`

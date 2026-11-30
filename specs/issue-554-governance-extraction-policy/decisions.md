## D1: Channel-scoped governance layer configuration mechanism

**Choice:** Use `policyOverrides` key (`governance-layers` → CSV value like `MCP_STRUCTURED`)
**Alternatives:**
- Dedicated typed field (`Channel.governanceLayers` List + V63 migration) — more type-safe but heavier for two layers
- Both (typed field + policyOverrides fallback) — maximum flexibility but most complexity
**Rationale:** Issue #550 explicitly says "follows the existing policyOverrides pattern". No migration needed, no new record field. Parse CSV from the string value. Scale-S issue warrants low blast radius.
**Trade-offs:** Less type-safe than a dedicated field — parsing happens at the consumption site. If governance layers grow beyond 4-5 options, a typed field may be warranted later.
**Sources:** Issue #550, Channel.policyOverrides, ChannelService.setPolicyOverrides()
**Exploration:** quick
**Status:** captured

## D2: MCP_STRUCTURED declaration surface — MCP boundary only

**Choice:** Add `template` and `template_fields` optional params to `QhorusTestHelper.sendMessage()` only. Convert to advisory evidence at the tool boundary, feeding the same `LedgerWriteService.populateTemplateMatch()` path as NLP_DETECT.
**Alternatives:**
- MessageDispatch + MCP boundary — adds template/templateFields to the core dispatch record for all consumers. More invasive, changes record for A2A/REST/connectors too.
- DispatchMessageRequest API only — narrow, doesn't cover MCP agents
**Rationale:** MCP agents are the primary consumer of structured declarations. Keeping conversion at the boundary means MessageDispatch stays unchanged — zero impact on other dispatch paths. The advisory pipeline is already proven to populate ledger template fields.
**Trade-offs:** If REST/A2A/connector paths later need structured declarations, they'll need their own boundary conversion. But those paths can be added incrementally.
**Sources:** QhorusTestHelper.sendMessage(), LedgerWriteService.populateTemplateMatch(), GovernanceActDetector.detect()
**Exploration:** quick
**Status:** captured

## D3: Structured advisory flow — extend GovernanceActDetector

**Choice:** Extend `GovernanceActDetector.detect()` with an optional `StructuredDeclaration` parameter. When non-null, it represents the MCP_STRUCTURED result. The detector compares it against NLP results internally and returns both + any mismatch advisory. Keeps all comparison logic in one place.
**Alternatives:**
- Pre-dispatch advisory list on MessageDispatch — adds `List<DispatchAdvisory>` to the core record
- Separate structured fields on MessageDispatch — templateName/templateFields/templateScore directly on the record
**Rationale:** D2 says MessageDispatch stays unchanged. Extending the detector keeps comparison logic centralized — the detector already produces the NLP advisory, so it's the natural place to compare against structured input.
**Trade-offs:** The structured declaration needs to reach the detector somehow. The tool boundary builds the StructuredDeclaration record and passes it through a lightweight mechanism (request-scoped holder bean that MessageService reads before calling the detector).
**Depends on:** D2 (MCP boundary only)
**Sources:** GovernanceActDetector.detect(), MessageService.dispatch() line 613-625
**Exploration:** quick
**Status:** captured

## D4: Side-channel mechanism — @RequestScoped holder

**Choice:** `StructuredDeclarationHolder` — a `@RequestScoped` CDI bean. Tool boundary calls `holder.set(declaration)`. `MessageService.dispatch()` reads `holder.get()` and passes it to `GovernanceActDetector.detect()`. Auto-cleared per request. CDI-free tests construct the POJO directly.
**Alternatives:**
- ThreadLocal on GovernanceActDetector — simpler for tests but leak risk on pooled threads
- Encode in MessageDispatch.telemetry() — semantically wrong, telemetry is EVENT-only
**Rationale:** Request-scoped is the standard Quarkus pattern for per-request state. No leak risk, no semantic abuse. CDI-free tests use the POJO constructor — no CDI container needed.
**Trade-offs:** Requires `@RequestScoped` to be active. Background/scheduled contexts (watchdog, delivery) don't set it — but those paths don't have structured declarations anyway. ContextNotActiveException must be guarded (Instance<> resolvable check or try-catch).
**Depends on:** D3 (extend GovernanceActDetector)
**Sources:** InboundTenancyContext pattern (runtime/identity/)
**Exploration:** quick
**Status:** captured

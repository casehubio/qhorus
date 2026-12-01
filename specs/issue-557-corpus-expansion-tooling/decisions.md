# Decisions — #557 Corpus Expansion Tooling

## D1: Pipeline architecture

**Choice:** Fine-grained MCP tools (Approach A) with playbook-composable contracts
**Alternatives:**
- Batch pipeline tool — hides stages, harder to debug, doesn't support partial workflows
- Service-layer only (no MCP tools) — agents can't use it, defeats hybrid workflow goal
**Rationale:** Each pipeline stage maps to a platform primitive (CollisionDetector, CorpusQualityHarness, VariationSeeder). Fine-grained tools compose for both agent and human workflows. Playbook-composable contracts mean each tool's output carries enough structured context for the next step to run without human intervention — enabling full automation via playbook orchestration. New tools go in a separate `CorpusExpansionApi` @McpDomain class (not GovernanceApi — that's for dispatch-time governance concerns).
**Trade-offs:** More tools to maintain, but each is simple and testable in isolation
**Sources:** GovernanceApi.java (existing MCP tool pattern), CollisionDetector.java, CorpusQualityHarness.java, CorpusVariationGenerator.java, playbook-bridge/ module
**Exploration:** quick
**Status:** revised (R1-07: clarified tool placement in separate @McpDomain)

## D2: Input source

**Choice:** Ledger query with sentinel marker (MessageLedgerEntry WHERE template_namespace = 'governance:unmatched')
**Alternatives:**
- Null inference (WHERE template_namespace IS NULL) — massive false positives: EVENTs, blank content, disabled matching all produce NULL without detection having run
- Runtime ring buffer — ephemeral, lost on restart, duplicates ledger data
- Log file parsing — fragile, requires log format stability
**Rationale:** Have GovernanceActDetector write a sentinel `governance:unmatched` for the Unmatched case. This creates a positive signal that detection ran and found nothing, distinguishable from "detection never ran." The query becomes precise with zero false positives.
**Trade-offs:** Requires a small change to GovernanceActDetector to write the sentinel advisory, and LedgerWriteService to record it
**Sources:** MessageLedgerEntryRepository.java, LedgerWriteService.java, GovernanceActDetector.java
**Exploration:** quick
**Status:** revised (R1-04: sentinel marker replaces null inference)

## D3: Expansion scope

**Choice:** Full expansion — patterns, templates, and namespaces — with differentiated approval gates
**Alternatives:** Restricted scope (patterns only) — rejected because the validation pipeline applies equally, but approval consequences differ by operation type.
**Rationale:** The tooling supports all three operations. The approval gate is differentiated: pattern additions require validation passing; template additions require validation + explicit confirmation; namespace creation requires validation + explicit confirmation + rationale. The differentiation is in the approval workflow, not the tooling scope.
**Trade-offs:** More complex approval logic for templates/namespaces, but this is proportional to the impact of the operation
**Sources:** CollisionDetector.java, CorpusQualityHarness.java
**Exploration:** quick
**Status:** revised (R1-05: added differentiated approval gates)

## D4: Staging persistence

**Choice:** Database table with SPI (CorpusCandidateStore in api/store/)
**Alternatives:**
- In-memory registry — lost on restart, no review workflow support
- File-based staging — awkward filesystem access from MCP layer
**Rationale:** Candidates persist across restarts, are queryable via MCP, and support multi-session review workflows. SPI follows the standard qhorus store pattern (interface in api/, JPA impl in runtime/, InMemory in persistence-memory/). Database is also the durable store for approved patterns (see D5 revision).
**Trade-offs:** New migration (V63), new entity, but follows established patterns exactly
**Sources:** Standard qhorus store pattern (ChannelStore, MessageStore, etc.)
**Exploration:** quick
**Status:** revised (R1-02: DB is now also the approved-pattern durable store)

## D5: Approval effect

**Choice:** Hot-load into registry from DB; classpath YAML remains bootstrap-only
**Alternatives:**
- Hot-load + YAML write — classpath resources cannot be written at runtime (jar, container, native image); no CorpusWriter exists; dual-write has no transactional guarantee
- YAML commit only — requires restart to take effect
- Hot-load only (no durable store) — patterns lost on restart
**Rationale:** Approved candidates persist in the CorpusCandidateStore (D4). On approval, the pattern is hot-loaded into InMemoryTemplateRegistry via replaceOrRegister(). On startup, GovernanceCorpusBootstrap loads classpath YAML first, then supplements with approved candidates from the DB. This separates shipped corpus (YAML, in source control) from runtime-expanded corpus (DB). Multi-node: changes are node-local until restart, same limitation as PresenceService and CompilationCache — documented, not solved.
**Trade-offs:** Startup load path needs augmentation; multi-node convergence depends on restart
**Sources:** UnifiedTemplateRegistry.replaceOrRegister(), GovernanceCorpusBootstrap.loadCorpus(), CorpusLoader
**Exploration:** quick
**Status:** revised (R1-02: dropped YAML write; R1-08: acknowledged multi-node limitation)

## D6: LLM-backed pattern generation

**Choice:** Include — build VariationSeeder implementation backed by LLM
**Alternatives:**
- Defer — build discovery + validation only, manual pattern authoring
- Stub only — wire SPI but no-op implementation
**Rationale:** Platform CorpusVariationGenerator.run(namespace, seeder, registry, outputPath, threshold) already exists and orchestrates the full generation + quality evaluation cycle. VariationSeeder is a @FunctionalInterface with no existing implementation — we build the first one, backed by LLM. This completes the full pipeline: discover → generate → validate → stage.
**Depends on:** D1 (pipeline architecture — generate_variations is one of the fine-grained tools), D7 (LLM seeder goes in optional module)
**Trade-offs:** Building first VariationSeeder impl is new work, not just wiring
**Sources:** CorpusVariationGenerator.java (platform/template-registry-llm), VariationSeeder.java (platform/template-registry-api)
**Exploration:** quick
**Status:** revised (R1-03: clarified VariationSeeder has no existing impl)

## D7: Module placement — split

**Choice:** Core tooling in runtime; LLM-backed VariationSeeder in optional module
**Alternatives:**
- Everything in runtime — pulls LLM dependency into every deployment
- Everything in new module — unnecessary separation for core tooling that doesn't need LLM
**Rationale:** Store SPI in api/store/. Core expansion services (staging, validation, approval, hot-load) in runtime-core + runtime — they depend on InMemoryTemplateRegistry, GovernanceActCatalogue, and the ledger, all already in runtime. LLM-backed VariationSeeder in a new optional `corpus-llm/` module — activated by classpath presence, same pattern as playbook-bridge, compliance-report, slack-channel. Keeps LLM deps optional.
**Trade-offs:** One new module for the LLM seeder, but follows established optional-module pattern
**Sources:** GovernanceCorpusBootstrap.java, playbook-bridge/ module pattern, compliance-report/ module pattern
**Exploration:** quick
**Status:** revised (R1-06: split core from LLM-dependent code)

## D8: Approval granularity

**Choice:** Both single and batch approval tools
**Alternatives:**
- Single only — playbooks loop over candidates, more round-trips
- Batch only — loses fine-grained control for human review
**Rationale:** approve_candidate for surgical human review, approve_validated for playbook automation (approves all candidates that passed validation in one call). Different users of the same pipeline need different granularity.
**Depends on:** D1 (pipeline architecture)
**Trade-offs:** Two approval tools instead of one, but the batch variant is a thin wrapper
**Sources:** Playbook-bridge module patterns
**Exploration:** quick
**Status:** captured

## D9: Candidate lifecycle states

**Choice:** Four-state lifecycle: STAGED → APPROVED or REJECTED; APPROVED → DEACTIVATED
**Alternatives:** None — lifecycle states are a necessary consequence of D4 (staging persistence) and the hybrid approval workflow
**Rationale:** STAGED = candidate awaiting review. APPROVED = hot-loaded and active. REJECTED = reviewed and declined (with reason, retained for learning). DEACTIVATED = previously approved, now reversed (hot-unloaded from registry). This supports rollback (R1-10) without deletion — the full history is queryable. Approval and deactivation fire audit EVENTs to the normative ledger for traceability (R1-15).
**Depends on:** D4 (staging persistence), D5 (approval effect)
**Trade-offs:** Slightly more complex entity, but essential for a production approval workflow
**Sources:** CommitmentState.java (existing lifecycle enum pattern), WatchdogAction.java
**Exploration:** quick (surfaced by decision review R1-10, R1-15)
**Status:** captured

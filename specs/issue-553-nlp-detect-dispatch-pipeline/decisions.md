## D1: LLM fallback strategy

**Choice:** Wire AdaptiveTemplateRegistry from platform
**Alternatives:**
- Governance-specific LLM fallback — more control, duplicates platform capability
- Corpus-only, defer LLM — keeps #553 smaller but misses the LLM detection requirement
**Rationale:** Platform already has AdaptiveTemplateRegistry with embedding rescue + LlmAdaptiveFallback. Reusing it avoids duplication and gets the full cascade (regex → NLP structural → embedding → LLM) for free.
**Trade-offs:** Takes a dependency on casehub-platform-template-registry-llm and langchain4j. Requires EmbeddingModel and ChatModel on classpath for full capability (degrades gracefully without them).
**Sources:** AdaptiveTemplateRegistry.java (platform/template-registry-llm), LlmAdaptiveFallback.java
**Exploration:** quick
**Status:** captured

## D2: Detection site in dispatch pipeline

**Choice:** Replace observer with dispatch-time advisory
**Alternatives:**
- Keep observer, add gap detection alongside — preserves existing pattern but two code paths
- Both — advisory for gap detection, observer for matching — separation of concerns but complexity
**Rationale:** Single code path through the advisory pathway. LedgerWriteService.record() already scans advisories for template_name evidence keys and populates ledger template fields. Eliminates the secondary updateTemplateMatch() call.
**Trade-offs:** Removes GovernanceActMatchingObserver, which is a working piece of code. The dispatch-time path runs in the same transaction as persist, so matching failures could affect dispatch (mitigated by try-catch isolation).
**Sources:** MessageService.dispatch() (line 324+), LedgerWriteService.record() advisory overload, GovernanceActMatchingObserver.java
**Exploration:** quick
**Status:** captured

## D3: Gap detection scope

**Choice:** Template match implies commitment → check CommitmentStore
**Alternatives:**
- All matches check for commitment alignment — more comprehensive but more complex
- Defer to #550 — gap detection is part of composable extraction policy
**Rationale:** Implicit commitments and agreements are the primary gap signal. When the template match namespace is governance:implicit (implicit_commitment or implicit_agreement), checking CommitmentStore for the sender+channel is a focused, low-cost check.
**Trade-offs:** Only detects gaps for implicit acts, not for explicit acts that failed to create commitments (e.g. a COMMAND whose commitment open failed). Full alignment checking deferred to #550.
**Sources:** CommitmentStore.findOpenByObligor(), BuiltInGovernanceActs.IMPLICIT_COMMITMENT/IMPLICIT_AGREEMENT
**Exploration:** quick
**Status:** captured

## D4: LLM gating strategy

**Choice:** Corpus first, LLM only on Unmatched with applicable templates
**Alternatives:**
- Config-gated LLM — consumers opt in, corpus-only by default
- Always run LLM — maximum detection but high cost
**Rationale:** Corpus matching is fast (regex). LLM should only fire when: (1) corpus returns Unmatched AND (2) the message type has applicable governance templates (resolveNamespaces is non-empty). STATUS/EVENT messages with no applicable templates skip LLM entirely.
**Trade-offs:** Messages that partially match a template but are truly unrelated will still trigger LLM inference. The applicable-templates gate mitigates this for most message types.
**Sources:** GovernanceActMatchingService.resolveNamespaces(), AdaptiveTemplateRegistry cascade
**Exploration:** quick
**Status:** captured

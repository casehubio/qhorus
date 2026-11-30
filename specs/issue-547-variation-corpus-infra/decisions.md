## D1: Module placement

**Choice:** runtime-core POJO + runtime/cdi wrapper
**Alternatives:**
- Directly in runtime/governance/ — simpler but breaks the established runtime-core POJO pattern
- New optional module governance-matching/ — unnecessary module sprawl for core governance infrastructure
**Rationale:** Follows the CausalGraphService, QhorusDashboardService, QhorusEntityMapper pattern. CDI-free testability. runtime-spring compilation compatibility.
**Trade-offs:** Two classes instead of one (POJO + CDI wrapper)
**Sources:** runtime-core/src/main/java/io/casehub/qhorus/runtime/ledger/CausalGraphService.java, runtime/src/main/java/io/casehub/qhorus/runtime/cdi/CdiCausalGraphService.java
**Exploration:** quick
**Status:** captured

## D2: Corpus loading strategy

**Choice:** Classpath resource loading at startup
**Alternatives:**
- Config-driven directory loading — unnecessary flexibility for committed source files
- Lazy loading on first match — slower first match, more complex, no benefit
**Rationale:** Corpus is committed source code in api/src/main/resources/corpus/governance/. StartupEvent observer + CorpusLoader.loadDirectory() is the natural lifecycle. Same pattern as ChannelConfigBootstrap.
**Trade-offs:** Cannot load external corpus dirs without code change (acceptable for committed source)
**Sources:** api/src/main/resources/corpus/governance/, platform template-registry-api CorpusLoader.java
**Exploration:** quick
**Status:** captured

## D3: Match result recording

**Choice:** Direct update on existing MessageLedgerEntry
**Alternatives:**
- Write attestation on the entry — adds a new attestation type, more complex
- Dispatch system EVENT — adds message volume for every match
**Rationale:** MessageLedgerEntry already has template_namespace/name/fields/score columns (V2010 migration from #546). Observer enriches the existing entry after dispatch. One record per message, no volume growth.
**Trade-offs:** Requires a new repository update method. The update happens after the initial ledger write (eventual consistency within the same observer execution).
**Sources:** LedgerWriteService.record() 6-arg overload, V2010 migration
**Exploration:** quick
**Status:** captured

## D4: Fallback logging

**Choice:** Log unmatched at WARN with structured data
**Alternatives:**
- No logging — loses the feedback signal for corpus expansion
- NearMiss only — more targeted but misses completely novel phrasings
**Rationale:** Creates the feedback loop the issue describes: "When the LLM fallback fires, log it." Without LLM fallback in scope, the WARN log is the equivalent signal for humans to identify patterns that need adding.
**Trade-offs:** Log volume for high-throughput channels. Mitigated by only logging messages with applicable types (not all messages).
**Sources:** Issue #547 body: "When the LLM fallback fires, log it"
**Exploration:** quick
**Status:** captured

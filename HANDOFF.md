# Session Handover

## What happened

Completed 4 issues in the governance act matching domain:

- **#549** — Complete-match mode. `PatternDiscriminator` strips weak corpus patterns at startup. Fixed CDI ambiguity (`@Typed`), `NlpTemplateRegistry` constructor, playbook-bridge test config.
- **#544** — NearMiss guidance in `DispatchAdvisory` evidence map via `PlaybookProtocolOutput`.
- **#553** — `GovernanceActDetector` replaces `GovernanceActMatchingObserver`. Dispatch-time detection through advisory pathway. Gap detection for implicit governance acts without commitment records.
- **Platform** — Spring parity exceptions for `template-registry-mf2` and `template-registry-nlp-svo`.

## Decisions

- NearMiss with advisories: separate advisory appended, not merged into each advisory's evidence (review fix).
- Gap detection scoped to `governance:implicit` namespace only; full alignment deferred to #550.
- Detection runs post-persist, pre-ledger-write; failures isolated with try-catch.

## Blockers

- `.queue` → `.plan` rename on notes branch needed before `work end` can run. Skills synced but the data file on the orphan branch was not migrated.

## Next action

Run `work end` to land the 3 done items (#556, #549+#544, #553) after the notes-branch data migration.

## References

| Artifact | Path |
|----------|------|
| Blog | `docs/blog/2026-11-30-mdp04-complete-match-and-detection.md` |
| Spec | `docs/specs/issue-553-nlp-detect-dispatch-pipeline/` |
| Plan | `plans/2026-11-30-nlp-detect-dispatch-pipeline.md` |
| Decisions | `specs/issue-553-nlp-detect-dispatch-pipeline/decisions.md` |

# Verification: casehub-work → qhorus dependency direction

**Issue:** #581
**Conclusion:** No circular dependency. Task event log replication is safe.

## Verified dependency direction

```
casehub-work ──depends-on──▶ casehub-qhorus-api
casehub-qhorus ──no-dependency──▶ casehub-work
```

**Direction is unidirectional: work → qhorus.**

### Evidence

1. `work/runtime/pom.xml` declares `casehub-qhorus-api` (compile scope)
2. `work/qhorus/pom.xml` (`casehub-work-qhorus` bridge module) declares `casehub-qhorus-api` (compile scope) and `casehub-qhorus` (test scope)
3. No POM in `casehub-qhorus` references any `casehub-work` artifact

### Task event log replication impact

D10 (domain capability taxonomy) defines five event-log types including work coordination. Adding task event log replication types to `qhorus-api` or `p2p-api` preserves the existing direction:

```
work ──consumes──▶ qhorus-api (replication types live here)
```

Work consumes the replication types from qhorus. Qhorus defines the event log abstraction. No new edge is created.

### Note on desiredstate-adapter cycle concern

`work/desiredstate-adapter/pom.xml` documents a known concern: `connectors → desiredstate → work → qhorus → connectors`. This is about the connectors *repo* (casehubio/connectors), not qhorus's own connector-backend modules. Qhorus does not depend on the connectors repo. This concern is unrelated to the work → qhorus direction.

## Recommendation

Proceed with task event log replication work. No dependency changes needed.

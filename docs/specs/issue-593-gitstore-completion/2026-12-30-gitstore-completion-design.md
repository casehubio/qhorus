# GitStore Completion — Design Specification

**Branch:** issue-593-gitstore-completion
**Date:** 2026-12-30
**Status:** Draft
**Issue:** casehubio/qhorus#593

---

## 1. Scope

This spec completes the `GitStore` implementation described in the #580
replicated shared state spec (§5). The current `GitStore` (141 lines)
implements the write path and passes the `LocalStore` contract. Six
features from the spec are scaffolding or missing entirely.

### What's missing

| # | Gap | Current state | Target |
|---|-----|---------------|--------|
| 1 | Branch-per-peer naming | Writes to whatever branch is checked out | `refs/peers/<base58-agentDid>/main` |
| 2 | `onPushFailed` notification | Push failure logged as WARNING | Fires `CollectionListener.onPushFailed(key, cause)` |
| 3 | Fetch/pull read path | No fetch; `read()` returns local file only | Periodic fetch (default 30s), merge, `onChanged` per changed file |
| 4 | Conflict resolution per semantic | `semantic` field stored but unused | LAST_WRITE: HLC-based resolution; APPEND/COLLECT: branch-per-peer + union merge |
| 5 | Convergence notification | `convergenceWindowSeconds` config exists but unused | `onConverged(key, value)` fires after quiescence window |
| 6 | CDI wiring | None | Config-driven `GitStoreProducer` in `p2p-quarkus` |

### What's NOT changing

- `LocalStore<K, V>` interface — unchanged
- `CollectionListener<K, V>` interface — unchanged (already has all needed methods)
- `ReplicatedCollectionImpl` — unchanged (already bridges `LocalStore` changes to listeners)
- Gossip replication — unaffected (GitStore is self-replicating, no gossip)
- Event log integration — unchanged (already works via `ReplicatedCollectionImpl.postAuditEvent`)

### Decisions summary

| # | Decision | Choice |
|---|----------|--------|
| D1 | Thread safety | Two-phase fetch: `git fetch` without lock, lock only for merge |
| D2 | Fetch scheduler | `ScheduledExecutorService` with virtual thread factory, `AutoCloseable` |
| D3 | CDI producers | Config-driven declarative under `casehub.qhorus.p2p.git` |

Full decision records: `.notes/specs/issue-593-gitstore-completion/decisions.md`

---

## 2. GitStore Internal Changes (p2p-git)

### 2.1 Branch-per-peer naming

The `repo()` factory method creates or checks out the branch
`refs/peers/<base58-agentDid>/main` using the existing `Base58Btc`
encoder from `p2p-core`.

- On `git init` (new repo): the first commit lands on this branch.
- On `git open` (existing repo): the branch is created from the current
  HEAD if absent, then checked out.

All writes commit to this peer-specific branch. No writes to `main` or
any shared branch.

The base58-encoded DID produces valid Git ref components (alphanumeric,
no path separators). `refs/peers/` is a namespace convention — JGit
treats it as an ordinary ref prefix.

### 2.2 Thread safety

A `ReentrantLock gitLock` guards working-tree mutations (add, commit,
merge, checkout). Two-phase fetch (D1):

1. `git.fetch()` runs WITHOUT the lock — safe because fetch only updates
   `.git/objects` and remote tracking refs, not the working tree or index
2. Lock acquired → merge remote changes → fire listeners → release lock
3. `write()` and `remove()` acquire the lock for `git add` + `commit`

A write that lands between fetch and merge is safe: the merge
incorporates it. The lock bounds write latency to merge time (fast,
local), not network latency (slow, remote).

### 2.3 onPushFailed

A new `List<CollectionListener<String, byte[]>> collectionListeners`
field, populated via `registerCollectionListener(CollectionListener)`.
This is distinct from the `BiConsumer` list (the `LocalStore` contract).

When `asyncPush()` catches an exception, it iterates
`collectionListeners` and calls `onPushFailed(key, cause)`. Two cases:

- **After `write(key, value)`:** the key is known — fire for that key.
- **After `triggerSync()`:** the push covers all pending commits. Track
  unpushed keys in a `Set<String> pendingPushKeys` (added on write,
  cleared on successful push). On failure, fire `onPushFailed` for
  each key in the set.

### 2.4 Fetch read path

New `startFetching(long intervalSeconds)` method creates a
`ScheduledExecutorService` (D2) and schedules `fetchAndMerge()` at
fixed rate.

`fetchAndMerge()`:

1. Fetch all remote refs (no lock). If fetch fails (network error), log
   and return — retry on next cycle.
2. Compare local branch HEAD with fetched remote tracking ref. If no new
   commits, return.
3. Record old HEAD SHA before merge.
4. Acquire `gitLock`.
5. Merge remote changes into local branch (fast-forward when possible,
   strategy-based merge when diverged — see §2.5).
6. Diff old HEAD vs new HEAD to identify changed files.
7. For each changed file: fire the registered `BiConsumer` listener
   (`LocalStore.registerChangeListener`) with `(key, newValue)`. For
   deleted files: fire with `(key, null)`.
8. Release `gitLock`.

For peer branches (`refs/peers/*/main`): fetch retrieves all peer
branches. The merge-per-semantic logic (§2.5) reconciles peer state
into the local working tree.

`triggerSync()` submits an immediate `fetchAndMerge()` to the executor
alongside the periodic schedule.

### 2.5 Conflict resolution per semantic

When merging remote changes, behaviour depends on the collection's
`CollectionSemantic`:

**LAST_WRITE:**
- Fast-forward if possible (no divergence).
- On true conflict (divergent histories for same file): compare HLC
  timestamps from commit metadata. The commit message convention
  `put: <key>` is extended to include HLC: `put: <key> hlc=<wall>:<counter>`.
- Accept the version with the higher HLC. If local wins, force-push the
  peer branch on the next push cycle. If remote wins, overwrite local
  file and commit.
- HLC tiebreaker: if wall clocks are identical, the lexicographically
  higher agentDid wins (consistent with `LwwRegister.merge()`).

**APPEND:**
- Each peer writes only to its own branch — no merge conflicts by
  construction.
- Reconciliation: read all `refs/peers/*/main` branches, union their
  file sets into the local working tree. Files are additive — no
  deletions. This matches GSet semantics (grow-only).

**COLLECT:**
- Same branch-per-peer strategy as APPEND.
- Files are treated as set documents. Reconciliation applies OrSet
  union: deserialize each peer's version via `CrdtSidecarSerializer`,
  merge, serialize the result back.

**Unresolvable conflicts** (corrupt metadata, 3-way merge failure with
conflict markers):
- File quarantined to `.conflicts/<key>` in the working tree
- `get(key)` on the quarantined key throws `CollectionConflictException`
- `tryGet(key)` returns `Optional.empty()`
- `onConflict(key)` fires on all registered `CollectionListener`s
- A `Set<String> conflictedKeys` tracks quarantined keys for the
  `get()`/`tryGet()` guard

### 2.6 Convergence notification

A `ConcurrentHashMap<String, Instant> lastChangeTime` tracks the most
recent change timestamp per key. Updated on every write, merge, or
listener callback.

After each fetch cycle, the convergence check runs:
- For each entry in `lastChangeTime`: if
  `Duration.between(lastChange, now) >= convergenceWindow` and no new
  changes arrived during this fetch cycle for this key:
  - Fire `onConverged(key, read(key))` on all `CollectionListener`s
  - Remove the entry from `lastChangeTime` (so it doesn't fire again
    until the next change)

The convergence window comes from a constructor parameter (default 5s),
sourced from `P2PConfig.convergenceWindowSeconds()` in the Quarkus
layer.

This is purely local — no network coordination, no peer ack.

### 2.7 AutoCloseable and lifecycle

GitStore implements `AutoCloseable`:
- `close()` calls `executor.shutdownNow()` (stops fetch scheduler),
  then `git.close()` (releases JGit resources)
- `startFetching()` is idempotent — calling it twice is a no-op
- `close()` is idempotent — safe to call multiple times

### 2.8 Constructor changes

The private constructor gains new parameters:

```java
private GitStore(Path workingDir, Git git, PeerIdentity identity,
                 CollectionSemantic semantic, String remoteUrl,
                 int convergenceWindowSeconds)
```

The `repo()` and `localOnly()` factory methods gain a
`convergenceWindowSeconds` parameter (default 5).

---

## 3. CDI Wiring (p2p-quarkus)

### 3.1 Config mapping

```java
@ConfigMapping(prefix = "casehub.qhorus.p2p.git")
public interface GitStoreConfig {
    @WithDefault("30")
    int fetchIntervalSeconds();

    Map<String, GitCollectionConfig> collections();

    interface GitCollectionConfig {
        String path();
        Optional<String> remoteUrl();
        @WithDefault("LAST_WRITE")
        String semantic();
        @WithDefault("true")
        boolean audited();
    }
}
```

Example config:
```properties
casehub.qhorus.p2p.git.fetch-interval-seconds=30
casehub.qhorus.p2p.git.collections.compliance-templates.path=/data/compliance
casehub.qhorus.p2p.git.collections.compliance-templates.remote-url=https://github.com/org/compliance
casehub.qhorus.p2p.git.collections.compliance-templates.semantic=APPEND
casehub.qhorus.p2p.git.collections.compliance-templates.audited=true
```

### 3.2 Producer bean

A `@Singleton` `GitStoreProducer`:

- **`@PostConstruct`:** Iterates `config.collections()`. For each entry:
  1. Creates a `GitStore` via `GitStore.repo(path, remoteUrl, identity, semantic)`
  2. Calls `startFetching(config.fetchIntervalSeconds())`
  3. Registers the collection via the existing `CollectionBuilder` API
     (setting semantic, audited flag, GitStore as `LocalStore`)

- **`@PreDestroy`:** Calls `close()` on each `GitStore` instance.

- Uses the peer identity from the existing `QhorusPeerProducer`.

### 3.3 Optional dependency

`p2p-quarkus` adds an optional (provided-scope) dependency on `p2p-git`.
The `GitStoreProducer` bean is activated only when `GitStore` is on the
classpath — guarded by a build-time check. If `p2p-git` isn't present,
no GitStore beans are created and the config section is ignored.

### 3.4 Convergence window

Reuses the existing `P2PConfig.convergenceWindowSeconds()` (already
declared, default 5s). Passed to each GitStore at construction.

---

## 4. Test Strategy Outline

### Unit tests (p2p-git)

- Branch-per-peer: verify commits land on `refs/peers/<did>/main`
- Write + fetch round-trip: two GitStores sharing a bare remote, write
  on A, fetch on B, verify B sees the value
- onPushFailed: mock a failing remote, verify listener fires
- Conflict resolution per semantic (LAST_WRITE, APPEND, COLLECT):
  divergent writes on two stores, fetch + merge, verify correct winner
- Convergence: write, wait > window, verify onConverged fires
- Quarantine: force an unresolvable merge conflict, verify get() throws,
  onConflict fires
- Thread safety: concurrent writes + fetches, verify no corruption
- AutoCloseable: verify close() stops executor and releases JGit

### Integration tests (p2p-quarkus)

- Config-driven collection: verify GitStoreProducer creates and
  registers a collection from config
- Lifecycle: verify PreDestroy closes all GitStore instances
- Missing p2p-git: verify no failures when p2p-git not on classpath

---

## References

- #580 spec §5: `docs/specs/issue-580-p2p-git-backed-ledger-sync/2026-12-30-replicated-shared-state-design.md`
- Decisions: `.notes/specs/issue-593-gitstore-completion/decisions.md`
- Current GitStore: `p2p-git/src/main/java/.../git/GitStore.java`
- LocalStore SPI: `p2p-api/src/main/java/.../collection/LocalStore.java`
- CollectionListener SPI: `p2p-api/src/main/java/.../collection/CollectionListener.java`
- P2PConfig: `p2p-quarkus/src/main/java/.../config/P2PConfig.java`
- Base58Btc: `p2p-core/src/main/java/.../identity/Base58Btc.java`
- Protocol: `scheduled-service-cross-tenant-stores.md` — fetch uses plain executor, not `@Scheduled`, so not directly applicable but noted for awareness

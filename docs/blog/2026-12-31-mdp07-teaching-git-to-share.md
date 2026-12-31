---
layout: post
title: "Teaching Git to Share Without Fighting"
date: 2026-12-31
entry_type: note
subtype: diary
projects: [casehubio/qhorus]
tags: [p2p, git, concurrency, jgit]
series: issue-593-gitstore-completion
---

# Teaching Git to Share Without Fighting

GitStore had a write path. It could commit files, push them to a remote, and
report itself as self-replicating. What it couldn't do was read — no fetch, no
merge, no way for peer B to see what peer A wrote. It also had no concept of
identity in its branch structure: every peer wrote to whatever branch happened
to be checked out, which meant two peers sharing a remote would trample each
other's pushes.

This session gave GitStore three things: an identity-based branch namespace,
a fetch loop with a locking model that doesn't block writers during network I/O,
and push failure notifications that actually reach the application layer instead
of vanishing into log warnings.

## Branch-Per-Peer: Eliminating Conflicts by Construction

The spec calls for each peer to write to `refs/peers/<base58-agentDid>/main` —
a branch derived from the peer's DID, encoded with Base58Btc to produce valid
Git ref components. The DID is deterministic from the peer's Ed25519 key pair,
so the branch name is stable across restarts without coordination.

![Branch-per-peer architecture](images/branch-per-peer.svg)

This is the design choice that makes APPEND and COLLECT semantics tractable on
Git. Each peer owns its branch exclusively. Push conflicts are impossible by
construction — there's nothing to race against. The reconciliation step (not yet
implemented — that's Task 4) will read all `refs/peers/*/main` branches and
union their content according to the collection's semantic. LAST_WRITE is the
only semantic where two peers can genuinely conflict on the same key, and that's
resolved by HLC comparison, not by Git merge.

The factory method handles branch creation at construction time. For new repos,
it creates an empty initial commit (JGit requires at least one commit before
branch creation), then creates and checks out the peer branch. For existing
repos, it creates the branch if absent and checks it out. This was originally
done inside `write()` via an `ensurePeerBranch()` helper — Claude caught the
problem when the concurrent writes test started failing intermittently. The
branch setup needed to happen once, at construction, not on every write.

## Two-Phase Fetch: The Lock That Doesn't Block

The natural instinct is a single `ReentrantLock` around all Git operations.
That works, but it couples write latency to network latency — a writer blocks
while `git fetch` waits on the remote, which could be seconds over a real
network.

The insight: `git fetch` only touches `.git/objects` and remote tracking refs.
It doesn't modify the working tree or the index. So we split the fetch into
two phases: network I/O runs without the lock, then the lock is acquired only
for the merge step (reading fetched content, writing to the working tree, firing
listeners).

![Two-phase fetch locking model](images/two-phase-fetch-locking.svg)

A write that lands between fetch and merge is safe — the merge incorporates it.
Write latency is bounded by merge time (fast, local disk operations), not by
how long the remote takes to respond.

## The JGit Push That Did Nothing

The most time-consuming debugging of the session wasn't a logic bug — it was a
silent no-op. JGit's `git.push().setRemote("origin").call()` with no explicit
refspec follows Git's default push behaviour: push matching branches. If there's
no matching branch on the remote (which there isn't for a freshly initialised
bare repo with a hierarchical peer branch name), it pushes nothing. No error.
No warning. The `PushResult` comes back clean.

The fix was an explicit refspec:

```java
String refSpec = "refs/heads/" + peerBranchName()
               + ":refs/heads/" + peerBranchName();
git.push().setRemote("origin")
   .setRefSpecs(new RefSpec(refSpec))
   .call();
```

This is the kind of thing that burns an hour because every visible signal says
"success." The push completes, the test sleeps, the fetch runs, the read returns
null, and you're debugging the fetch path when the problem was upstream. The
concurrent test failures from the branch setup issue masked this for a while —
two different bugs producing the same symptom (null reads).

## What's Left

Three of eight tasks are done. The remaining five are the interesting ones:
HLC-based conflict resolution for LAST_WRITE, GSet/OrSet reconciliation for
APPEND and COLLECT, convergence notification after a quiescence window, and the
CDI wiring that makes all of this declarative in Quarkus. The spec describes
all of these in detail — the design decisions are made, it's implementation from
here.

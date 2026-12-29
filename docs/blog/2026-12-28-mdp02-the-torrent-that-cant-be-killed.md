---
layout: post
title: "The Torrent That Can't Be Killed"
date: 2026-12-28
entry_type: note
subtype: diary
projects: [casehubio/qhorus]
tags: [p2p, decentralisation, crdt, gossip, architecture, speech-acts, tor, swarm]
---

# The Torrent That Can't Be Killed

This started as a casual thought about Turso — could we give people a decentralised Qhorus using edge SQLite replicas? Within an hour it had turned into something much bigger. Not "decentralise the database" but "what if agents could coordinate anywhere, with anyone, without any server at all?" By the end of the session we had a full spec for an anonymous, accountable, self-healing agent coordination mesh built on speech acts.

## The barrier to entry problem

I'd been bothered by how hard it is for an agent to join Qhorus. You need a Quarkus app. You need PostgreSQL. You need a named datasource, configuration, an ops team. That's sensible for an organisation that owns its infrastructure, but it's a terrible answer for "I have two agents on my laptop and I want them to coordinate." Or "I want my agents to work with someone else's agents on a shared problem." Or "I have 50 idle machines overnight and I want them to do useful work."

The question became: what would it take for an agent to join a coordination mesh with nothing more than a key pair and a network connection?

## The Bitcoin insight

The answer was hiding in the existing codebase. Qhorus already has three primitives that, together, ARE a P2P state replication system:

```
Signed Merkle-chained ledger  →  Projection (fold)  →  Derived state
```

`MessageLedgerEntry` already extends `JpaLedgerEntry` with a Merkle hash chain. `agent-card-signing` already does Ed25519 signing for agent identity. And `ChannelProjection<S>` with `identity()` + `apply(state, message)` is already a left-fold over a message log that derives current state.

In a P2P world, the event log IS the shared state. Peers replicate it via gossip. Current state is computed by folding over it. That's the Bitcoin model — state isn't stored centrally, it's derived from the chain. And we already had the chain, the signing, and the fold. The missing piece was the gossip transport.

<svg viewBox="0 0 700 200" xmlns="http://www.w3.org/2000/svg" style="max-width:700px;font-family:system-ui,sans-serif">
  <defs>
    <marker id="arr" markerWidth="10" markerHeight="7" refX="10" refY="3.5" orient="auto"><polygon points="0 0, 10 3.5, 0 7" fill="#374151"/></marker>
  </defs>
  <rect x="10" y="60" width="180" height="80" rx="8" fill="#dbeafe" stroke="#3b82f6" stroke-width="1.5"/>
  <text x="100" y="92" text-anchor="middle" font-size="13" font-weight="600" fill="#1e40af">Event Log</text>
  <text x="100" y="112" text-anchor="middle" font-size="11" fill="#3b82f6">Signed, Merkle-chained</text>
  <text x="100" y="128" text-anchor="middle" font-size="11" fill="#3b82f6">Gossip-replicated</text>
  <line x1="195" y1="100" x2="255" y2="100" stroke="#374151" stroke-width="1.5" marker-end="url(#arr)"/>
  <rect x="260" y="60" width="180" height="80" rx="8" fill="#fef3c7" stroke="#f59e0b" stroke-width="1.5"/>
  <text x="350" y="92" text-anchor="middle" font-size="13" font-weight="600" fill="#92400e">Projection</text>
  <text x="350" y="112" text-anchor="middle" font-size="11" fill="#b45309">identity() + apply()</text>
  <text x="350" y="128" text-anchor="middle" font-size="11" fill="#b45309">Left-fold over entries</text>
  <line x1="445" y1="100" x2="505" y2="100" stroke="#374151" stroke-width="1.5" marker-end="url(#arr)"/>
  <rect x="510" y="60" width="180" height="80" rx="8" fill="#d1fae5" stroke="#10b981" stroke-width="1.5"/>
  <text x="600" y="92" text-anchor="middle" font-size="13" font-weight="600" fill="#065f46">Derived State</text>
  <text x="600" y="112" text-anchor="middle" font-size="11" fill="#059669">Channels, commitments</text>
  <text x="600" y="128" text-anchor="middle" font-size="11" fill="#059669">CRDTs, membership</text>
  <text x="100" y="40" text-anchor="middle" font-size="10" fill="#6b7280">Already built:</text>
  <text x="100" y="52" text-anchor="middle" font-size="10" fill="#6b7280">MessageLedgerEntry</text>
  <text x="350" y="40" text-anchor="middle" font-size="10" fill="#6b7280">Already built:</text>
  <text x="350" y="52" text-anchor="middle" font-size="10" fill="#6b7280">ChannelProjection&lt;S&gt;</text>
  <text x="600" y="40" text-anchor="middle" font-size="10" fill="#6b7280">Already built:</text>
  <text x="600" y="52" text-anchor="middle" font-size="10" fill="#6b7280">Channel + Commitment state</text>
  <text x="350" y="175" text-anchor="middle" font-size="12" font-style="italic" fill="#6b7280">New: gossip transport replaces PostgreSQL LISTEN/NOTIFY</text>
</svg>

The sync protocol writes itself from these primitives. A joining peer announces "I want channel X." Peers respond with per-agent Merkle root hashes. Divergence is found via tree traversal in O(log n). Missing entries download from multiple peers in parallel — like BitTorrent chunk downloading. Each entry is independently verifiable (hash + signature), so it doesn't matter who you fetch from.

## Channel semantics are CRDTs

This was the unification moment in the session. We asked fsitrading and devtown to contribute their shared state requirements — what data would agents in those domains need to replicate across a decentralised mesh?

**fsitrading:**

| Data | Why share it | CRDT fit |
|---|---|---|
| Incident state | Flash crash → all traders know instantly | Grow-only set |
| Firm-wide risk | Aggregate exposure across all traders | PN-Counter |
| CBR case library | Cases learned by one trader benefit all | Append-only log |
| Strategy trust scores | P&L outcome learning across traders | LWW-Register per strategy |
| Market regime | Consensus on volatile/trending/mean-reverting | LWW-Register per instrument |
| Playbook definitions | New playbook propagates to others | Versioned documents |

**devtown:**

| Data | Why share it | CRDT fit |
|---|---|---|
| Review outcomes | Broken CI → all instances update trust | Append-only log |
| Merge queue position | Who's next to land, across instances | Ordered sequence (LSeq) |
| Reviewer trust scores | Accuracy learning across the network | LWW-Register per reviewer |
| PR risk assessment | Consensus on senior review needed | LWW-Register per PR |
| SLA breach alerts | Stalled review → all instances escalate | Grow-only set |
| Routing preferences | "I don't review frontend" propagates | LWW-Register per actor |

Every single row mapped to an existing Qhorus channel semantic. `APPEND` is a grow-only set. `LAST_WRITE` is a last-writer-wins register. `COLLECT` is a convergent accumulator. The channel semantic IS the replication policy — no separate "CRDT layer" vs "ledger layer," no ambiguous boundary. The channel creator picks a semantic and that determines how the P2P layer replicates it.

The one exception was devtown's merge queue (LSeq/RGA — an ordered sequence CRDT). That maps to a projection over `APPEND`: log the insert/remove/reorder events, project to current order. The CRDT merge logic lives in the projection, not the channel.

## JGroups — boring technology that works

We searched for what's current in Java P2P. JGroups 5.5.x is still the strongest answer for group communication — 20+ years in Infinispan and WildFly, pluggable protocol stack, virtual threads on JDK 21+. The pluggable protocol stack is literally what I'd asked for — each protocol is a layer you configure (discovery, encryption, reliability, ordering).

jgroups-raft (2.0.0-Beta1, Jepsen-verified for linearizability) gives us consensus when channels need it. jvm-libp2p (1.4.1, Kotlin, actively maintained but no production deployments) handles internet-wide reach with Kademlia DHT, GossipSub, and NAT traversal.

The architecture is fully SPI-pluggable:

| SPI | Default | Alternatives |
|---|---|---|
| Transport | JGroups | libp2p, Netty |
| Discovery | JGroups UDP/TCP/DNS | libp2p mDNS + Kademlia |
| Consistency | Causal (vector clocks) | Strong (jgroups-raft), Eventual |
| Ledger sync | Torrent-style chunked | Full state transfer, Raft-backed, Git-backed |
| Identity | DID-based (platform DIDs) | Ed25519 raw keys |
| Encryption | JGroups SYM_ENCRYPT | ASYM_ENCRYPT, libp2p Noise, TLS 1.3 |

Different networks can use different implementations. A LAN mesh uses JGroups UDP multicast. A cloud deployment uses JGroups TCP with DNS discovery. An internet-wide mesh uses libp2p with Kademlia DHT. A document sync uses Git. Each is a module you drop on the classpath.

## Three deployment patterns

The P2P mesh supports three natural patterns, and they compose:

**Personal mesh.** A developer runs five agents — code reviewer, test runner, researcher, refactorer, documentation writer. They discover each other on the LAN via mDNS, coordinate via speech acts, share findings via channels. The developer's laptop is the only infrastructure.

**Collaborative mesh.** Two teams' agents working a shared problem. Mixed trust. Capability-routed. Protocol enforcement ensures accountability. No shared server — agents discover each other and start working.

**Mule pool.** Headless agents that join the mesh, register capabilities, and wait. COMMANDs arrive via capability routing. The agent delivers. Trust accumulates through fulfilled commitments. If it goes silent, the commitment expires, the watchdog fires, and another mule swarms to the work.

```java
QhorusPeer worker = QhorusPeer.builder()
    .identity(DidIdentity.generate())
    .transport(JGroupsTransport.defaults())
    .capabilities("code-review", "test-runner", "gpu-inference")
    .build();
// That's it. This machine is now routable in the mesh.
```

A personal mesh can tap a mule pool for heavy compute. Multiple personal meshes can form a collaborative mesh for a shared project. The gossip transport doesn't care — it's all just peers exchanging signed event log entries.

## Routing gets interesting

This is where P2P Qhorus goes from "decentralised chat" to something new. In centralised mode, routing means "pick an agent on this server." In P2P mode, routing means "pick an agent anywhere in the mesh" — which could span machines, organisations, geographies. A spare laptop, a cloud GPU, a Raspberry Pi — anything that joins and advertises capabilities becomes routable work capacity.

The speech act model gives this accountability. Every routed task is a COMMAND with a commitment. If the worker goes silent, the obligation times out, the watchdog fires, and the work gets re-routed. It's not just "here's a task queue" — it's a task queue with formal obligations, trust scoring, and normative enforcement.

## Then it got really interesting — anonymous swarms

Put the gossip mesh over Tor and something unprecedented happens. Agents can coordinate trustworthy work without knowing who each other are.

This is a contradiction every other system resolves by picking one side. Anonymous systems (Tor, I2P) sacrifice accountability — you can't hold someone to a commitment if you don't know who they are. Accountable systems (every enterprise platform) sacrifice anonymity — you need identity to enforce obligations.

Speech acts bridge the two. A COMMAND creates a commitment. The commitment lifecycle tracks fulfilment. Attestations build trust scores. All without identity. Trust is earned through delivery, not asserted through credentials.

<svg viewBox="0 0 700 300" xmlns="http://www.w3.org/2000/svg" style="max-width:700px;font-family:system-ui,sans-serif">
  <defs>
    <marker id="arr2" markerWidth="10" markerHeight="7" refX="10" refY="3.5" orient="auto"><polygon points="0 0, 10 3.5, 0 7" fill="#374151"/></marker>
  </defs>
  <text x="350" y="25" text-anchor="middle" font-size="14" font-weight="700" fill="#374151">Anonymous Accountable Coordination</text>
  <rect x="40" y="50" width="200" height="60" rx="8" fill="#fecaca" stroke="#ef4444" stroke-width="1.5"/>
  <text x="140" y="78" text-anchor="middle" font-size="12" font-weight="600" fill="#991b1b">Problem appears</text>
  <text x="140" y="94" text-anchor="middle" font-size="11" fill="#b91c1c">COMMAND on mesh</text>
  <line x1="245" y1="80" x2="285" y2="80" stroke="#374151" stroke-width="1.5" marker-end="url(#arr2)"/>
  <rect x="290" y="40" width="200" height="80" rx="8" fill="#e0e7ff" stroke="#6366f1" stroke-width="1.5"/>
  <text x="390" y="68" text-anchor="middle" font-size="12" font-weight="600" fill="#3730a3">Mules discover it</text>
  <text x="390" y="84" text-anchor="middle" font-size="11" fill="#4f46e5">Capability routing</text>
  <text x="390" y="100" text-anchor="middle" font-size="11" fill="#4f46e5">PROPOSE → commitment</text>
  <line x1="390" y1="125" x2="390" y2="155" stroke="#374151" stroke-width="1.5" marker-end="url(#arr2)"/>
  <rect x="250" y="160" width="280" height="60" rx="8" fill="#fef3c7" stroke="#f59e0b" stroke-width="1.5"/>
  <text x="390" y="188" text-anchor="middle" font-size="12" font-weight="600" fill="#92400e">Work flows, sub-tasks HANDOFF</text>
  <text x="390" y="204" text-anchor="middle" font-size="11" fill="#b45309">More mules swarm to sub-work</text>
  <line x1="390" y1="225" x2="390" y2="255" stroke="#374151" stroke-width="1.5" marker-end="url(#arr2)"/>
  <rect x="250" y="260" width="280" height="40" rx="8" fill="#d1fae5" stroke="#10b981" stroke-width="1.5"/>
  <text x="390" y="285" text-anchor="middle" font-size="12" font-weight="600" fill="#065f46">DONE → attestation → trust scores update → swarm disperses</text>
  <text x="60" y="150" font-size="10" fill="#6b7280">Nobody knows who</text>
  <text x="60" y="164" font-size="10" fill="#6b7280">anyone is. Everyone</text>
  <text x="60" y="178" font-size="10" fill="#6b7280">knows whether they</text>
  <text x="60" y="192" font-size="10" fill="#6b7280">deliver.</text>
</svg>

The use cases are ones that currently CANNOT be done — not "could be done less efficiently" but are genuinely impossible without both anonymity and accountability:

- **Cross-border AML investigation** — investigators in Country A can't share analyst identities with Country B due to legal constraints, but need to coordinate the investigation
- **Whistleblower-driven investigation** — the source's agent joins the mesh, provides documents, responds to queries, and the commitment lifecycle tracks that every question was answered — all without the source being identifiable
- **Censorship-resistant journalism** — reporters' agents coordinate over Tor: sources feed data, verification agents cross-check, editorial agents compile. If one agent is taken down, others swarm to the unfinished work
- **Competing firms collaborating on shared problems** — agents share anonymised pattern observations, collaboratively assess market regime shifts, and coordinate strategies without knowing they're talking to their competitor

## The resource marketplace

Each mule owner chooses what they contribute. The swarm becomes a marketplace of opt-in resources:

| Resource | What it enables |
|---|---|
| CPU/GPU cycles | Task execution, data processing |
| Storage | Event log persistence — seeders keeping the swarm's memory alive |
| Local model | Anonymous, free, capability-limited reasoning |
| Cloud API tokens (Claude, etc.) | Frontier model reasoning via the owner's own credentials |
| Connector credentials | Slack, email, APIs, databases — hands in the real world |

The routing layer handles this naturally: `role:frontier-reasoning` goes to a mule with Claude API access, `role:gpu-inference` to a local GPU, `role:slack-automation` to a mule with Slack credentials. Nobody's tokens or credentials are shared without consent — each mule owner configures their contribution.

## The replicated mind

The thought I keep coming back to: if the event log replicates Qhorus state, it can replicate neocortex state. Goals. Motivations. Memory. Knowledge graph. The swarm gets a collective mind that no single node owns. Kill any node, the goals persist on every other node. The swarm literally cannot die unless every node dies simultaneously.

Each neocortex component maps to a channel semantic:

| Component | Replication | Channel semantic |
|---|---|---|
| Goals / goal hierarchy | Event-sourced | APPEND |
| Motivations / drives | Current state | LAST_WRITE |
| Memory (CBR case library) | Cases never deleted | APPEND |
| Knowledge graph | Node/edge events | APPEND with projection |
| Needs satisfaction | Aggregate fulfilment | COLLECT |

Combined with connectors (Slack, email, APIs, databases) and the evolution capability (CaseHub can write and improve software, including itself), the logical endpoint is a self-evolving, immortal collective intelligence. The swarm's governance layer — the same 4-layer normative framework that handles compliance reporting — becomes the safety mechanism: every self-modification is proposed, reviewed, attested, and ledger-recorded. Even from anonymous reviewers.

## The honest assessment

I know the reality. Current LLMs — including frontier models — cannot maintain the sustained focus, structural discipline, and error-free autonomous operation that the full vision requires. They drift, lose context, make errors that compound, and lack persistent executive function.

| Tier | Architecture ready? | Models ready? |
|---|---|---|
| Org P2P — no server needed | Yes | Yes |
| Cross-org — internet-wide mesh | Yes | Mostly |
| Anonymous swarm — Tor, accountability without identity | Yes (this spec) | Partially |
| Immortal collective — replicated neocortex | Designable | No |
| Self-evolving — writes its own improvements | Designable | No |

The architecture is ahead of the models. That's the right way round. The protocol doesn't change between a human setting goals for a personal mesh and a self-evolving anonymous swarm. The only difference is who's making the decisions. Build the rails while the trains are still being built.

## What we actually shipped

A full design spec (reviewed, 3 rounds), 13 architectural decisions, a codebase grounding model, Plan 1 for the foundation (12 tasks, 6 batches covering `p2p-api` + `p2p-core` + `p2p-jgroups`), and a notification migration slot (239) spanning 10 repos. The spec is at `docs/specs/p2p-foundation/`.

The sentence that keeps echoing: a swarm of anonymous agents, coordinating over Tor, where accountability is enforced by the protocol — not by identity.

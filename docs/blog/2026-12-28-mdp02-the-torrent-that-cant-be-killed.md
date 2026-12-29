---
layout: post
title: "The Torrent That Can't Be Killed"
date: 2026-12-28
entry_type: note
subtype: diary
projects: [casehubio/qhorus]
tags: [p2p, decentralisation, crdt, gossip, architecture, speech-acts]
---

# The Torrent That Can't Be Killed

I'd been thinking about how hard it is for agents to join Qhorus. You need a Quarkus app. You need PostgreSQL. You need configuration. That's a sensible setup for an organisation that owns its infrastructure, but it's a terrible answer for "I have two agents on my laptop and I want them to coordinate."

The question was: what if Qhorus were peer-to-peer? Not "decentralise the database" but genuinely peer-to-peer — agents discover each other, exchange messages via gossip, and coordinate through speech acts without any server at all. Like BitTorrent, but for agent coordination.

## The existing primitives were already halfway there

This is the part I didn't expect. Qhorus already has a Merkle-chained ledger (`MessageLedgerEntry`), Ed25519 signing for agent identity (`agent-card-signing`), and `ChannelProjection<S>` — a left-fold SPI that derives state from a message log. In a P2P world, the event log IS the shared state. Peers replicate it via gossip. Current state is computed by folding over it. That's the Bitcoin model — state isn't stored, it's derived from the chain.

The sync protocol writes itself: a joining peer announces "I want channel X," peers respond with their Merkle root hash, and divergence is found via tree traversal in O(log n). Missing entries download from multiple peers in parallel — like BitTorrent chunk downloading. Each entry is independently verifiable (hash + signature), so it doesn't matter who you fetch from.

## Channel semantics are CRDTs

This was the unification moment. We had fsitrading and devtown contribute their shared state requirements — incident alerts, risk aggregation, trust scores, merge queues. Every single use case mapped to an existing channel semantic:

- `APPEND` — a grow-only set. Incidents, case libraries, review outcomes.
- `LAST_WRITE` — a last-writer-wins register. Trust scores, regime assessments, routing preferences.
- `COLLECT` — a convergent accumulator. Risk utilisation, counters.
- `BARRIER` — threshold-vote consensus. All contributors must respond.
- `EPHEMERAL` — fire-and-forget gossip. No persistence, no CRDT.

The channel semantic IS the replication policy. No separate "CRDT layer" vs "ledger layer." The channel creator picks a semantic, and that determines how the P2P layer replicates. The boundary problem disappears because there is no boundary.

## JGroups as the boring default

We searched for what's current in Java P2P. JGroups is still the strongest answer for group communication — 20+ years, battle-tested in Infinispan and WildFly, pluggable protocol stack, virtual threads on JDK 21+. jgroups-raft (2.0.0-Beta1, Jepsen-verified) gives us consensus when channels need it. jvm-libp2p (1.4.1, Kotlin) handles internet-wide reach with Kademlia DHT and NAT traversal, but isn't production-proven yet.

The whole thing is SPI-pluggable. JGroups is the default. libp2p is an alternative transport. Git is an alternative sync strategy for document-oriented state. And each can be swapped per deployment or per channel.

## Then it got interesting

A decentralised Qhorus doesn't just move messages around. It's a foundation for anonymous, accountable agent coordination. Put the gossip mesh over Tor, and agents can coordinate trustworthy work without knowing who each other are.

This is the contradiction every other system resolves by picking one side. Anonymous systems sacrifice accountability. Accountable systems sacrifice anonymity. Speech acts bridge the two: a COMMAND creates a commitment, the commitment lifecycle tracks fulfilment, attestations build trust scores — all without identity. Trust is earned through delivery, not asserted through credentials.

The mule pattern falls out naturally. A headless agent joins the mesh, registers capabilities, and waits. COMMANDs arrive via capability routing. The agent delivers. Trust accumulates. If it goes silent, the commitment expires, the watchdog fires, and another mule swarms to the work. No central scheduler. No identity.

## The replicated mind

The thought I keep coming back to: if the event log replicates Qhorus state, it can replicate neocortex state. Goals. Motivations. Memory. Knowledge graph. The swarm gets a collective mind that no single node owns. Kill any node, the goals persist on every other node. The swarm literally cannot die unless every node dies simultaneously.

Each mule owner chooses what they contribute — compute, storage, local model reasoning, cloud API tokens, connector credentials. The routing layer sends work to whoever has the right capabilities. The speech acts enforce that the work gets done. The collective mind drives what work to pursue.

I know the reality. Current LLMs cannot maintain the sustained focus this needs. They drift, lose context, make errors that compound. The architecture is ahead of the models. But that's the right way round — build the rails while the trains are still being built. The protocol doesn't change between a human setting goals for a personal mesh and a self-evolving anonymous swarm. Only the degree of autonomy changes.

## Five tiers, one protocol

The spec landed at five deployment tiers, each building on the last:

1. **Organisational P2P** — no server needed, agents on a LAN discover each other
2. **Cross-org** — internet-wide mesh via libp2p
3. **Anonymous swarm** — Tor transport, accountability without identity
4. **Immortal collective** — replicated neocortex, self-healing, self-directing
5. **Self-evolving** — the swarm writes and deploys its own improvements

Same speech acts at every tier. Same event log. Same projections. The only thing that changes is the transport underneath and who is making the decisions.

The spec is at `docs/specs/p2p-foundation/`. Plan 1 (the core: event log, CRDTs, Merkle sync, JGroups transport) is written. The sentence that keeps echoing: a swarm of anonymous agents, coordinating over Tor, where accountability is enforced by the protocol — not by identity.

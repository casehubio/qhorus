# P2P Mesh Verification Design

**Date:** 2027-01-02

## Problem

The P2P mesh has been built bottom-up: CRDTs, vector clocks, Merkle chains, trust scoring, gossip adapters, transport providers, anti-entropy, channels, commitments, governance, federation, collections, equivocation detection, sybil resistance. Each component has unit tests proving its own correctness. Two integration tests (`StandaloneMeshIntegrationTest`, `TwoNodeMeshIntegrationTest`) prove two peers can exchange messages via JGroups in a single JVM.

Nobody has stood up 3+ isolated peers in separate processes, let them gossip, partitioned one, and verified convergence after rejoin. The assembled system has never been tested as a system.

## What "works" means

Nine correctness properties, each provable at three isolation levels:

| # | Property | Pass condition |
|---|----------|----------------|
| P1 | **Transport delivery** | A sends a message, B receives it with matching payload and sender DID |
| P2 | **Gossip fan-out** | A broadcasts, all N-1 peers receive (not just direct neighbours) |
| P3 | **EventLog integrity** | Tampered entry (wrong hash, wrong signature) is rejected by every peer; valid entries accepted |
| P4 | **Causal ordering** | Entries replayed in causal order across all peers produce identical projection state |
| P5 | **Anti-entropy convergence** | After network partition heals, all peers converge to identical EventLog state |
| P6 | **Channel lifecycle** | Channel created on A is discoverable on B after gossip/sync; join and metadata propagate |
| P7 | **Commitment lifecycle** | OPEN→ACKNOWLEDGED→FULFILLED visible on both obligor and obligee peers |
| P8 | **Trust and condemnation** | Equivocating peer is condemned on all peers that receive the proof; sybil farmer's trust score is lower than honest peer's |
| P9 | **Collection convergence** | Concurrent CRDT writes from different peers converge to identical state |

## Three isolation levels

### Level 1: Deterministic simulator

**What it proves:** Algorithms are correct under all reachable states — partition, concurrent writes, equivocation, sybil rings, message loss, reordering, clock skew.

**What it cannot prove:** Real serialisation works, real transport discovery works, real process lifecycle works.

**Infrastructure:** A `SimulatedNetwork` class wrapping N `QhorusPeer` instances. Each peer gets a `SimulatedTransport` and `SimulatedDiscovery` connected to a shared in-memory message bus. The test controls:

- `deliverAll()` — flush all pending messages (synchronous, deterministic)
- `deliverTo(peer)` — deliver pending messages to one peer
- `partition(peer)` — drop all messages to/from a peer
- `heal(peer)` — restore connectivity
- `runAntiEntropy()` — trigger sync protocol between all connected peers
- `delay(peer, ms)` — add latency to a peer's message delivery
- `drop(probability)` — randomly drop messages at a given rate
- `assertConverged(channel)` — verify all connected peers have identical EventLog state for a channel

**Why this level matters:** It finds bugs that timing-dependent tests miss. A property-based test with jqwik can generate random sequences of operations (create channel, send command, partition, heal, equivocate, sybil-farm) across random topologies and verify convergence invariants hold. Millions of iterations, each taking microseconds. This is the cheapest way to find algorithmic bugs in the CRDT merge, vector clock ordering, and anti-entropy protocol.

**Test scenarios:**

| ID | Scenario | Properties tested | Peers |
|----|----------|-------------------|-------|
| S1.1 | 3 peers, sequential gossip | P1, P2, P4 | 3 |
| S1.2 | 3 peers, concurrent writes to same channel | P4, P5, P9 | 3 |
| S1.3 | 5 peers, partition one, diverge, heal, converge | P5, P6 | 5 |
| S1.4 | 3 peers, commitment lifecycle (obligor on A, obligee on B, observer on C) | P7 | 3 |
| S1.5 | 4 peers, one equivocates (forks chain), proof propagates to all | P3, P8 | 4 |
| S1.6 | Sybil ring (2 peers farming trust with each other) vs honest pair | P8 | 4 |
| S1.7 | Collection CRDT — concurrent puts from 3 peers, LWW and OR-Set convergence | P9 | 3 |
| S1.8 | Channel creation + join propagation via gossip | P6 | 3 |
| S1.9 | Tampered entry injection — wrong hash, wrong signature, replay | P3 | 3 |
| S1.10 | jqwik property: random operation sequence on random topology, assert convergence | P1-P9 | 3-7 |
| S1.11 | Split brain — 2+2 partition, both sides write, heal, converge | P5, P4 | 4 |
| S1.12 | Peer departure and rejoin — anti-entropy catches up full history | P5 | 3 |
| S1.13 | Governance violation detected by remote peer | P3 | 3 |

### Level 2: Multi-process on localhost

**What it proves:** Real serialisation, real transport discovery, real process isolation. Messages cross process boundaries via actual JGroups multicast or libp2p TCP. Process kill tests real failure handling — no graceful shutdown, JVM dies.

**What it cannot prove:** Network topology (NAT, firewall, separate subnets), real Tor/I2P routing.

**Infrastructure:** A `PeerMain` harness class that wraps `QhorusPeer.builder()` with:
- CLI args: `--transport jgroups|libp2p`, `--port N`, `--cluster-name X`, `--control-port N`
- A control socket (localhost TCP) accepting commands: `create-channel`, `send-command`, `get-state`, `get-log-size`, `get-commitment-state`, `shutdown`
- State dump via the control socket for assertions

The JUnit test uses `ProcessBuilder` to start 3 JVM processes, sends commands via the control socket, reads state via the control socket, and kills processes with `Process.destroyForcibly()` for partition simulation.

**Why this level matters:** It catches serialisation bugs (the in-memory simulator never serialises), discovery issues (JGroups cluster formation, libp2p bootstrap peer connection), and real concurrency issues (separate JVM heaps, no shared memory). It also proves the `PeerMain` harness works — which is the actual deployment artifact.

**Test scenarios:**

| ID | Scenario | Properties tested | Peers | Transport |
|----|----------|-------------------|-------|-----------|
| S2.1 | 3 peers form JGroups cluster, exchange gossip | P1, P2 | 3 | JGroups |
| S2.2 | 3 peers, commitment lifecycle end-to-end | P7 | 3 | JGroups |
| S2.3 | 3 peers, kill one, remaining 2 continue, restart killed peer, anti-entropy catches up | P5 | 3 | JGroups |
| S2.4 | 2 peers form libp2p mesh, GossipSub message exchange | P1, P2 | 2 | libp2p |
| S2.5 | 3 peers, channel creation propagates to all | P6 | 3 | JGroups |
| S2.6 | 3 peers, concurrent writes, causal ordering preserved | P4 | 3 | JGroups |
| S2.7 | Equivocation across processes — one peer forks its chain, others detect and condemn | P3, P8 | 3 | JGroups |
| S2.8 | Collection replication across processes | P9 | 3 | JGroups |

### Level 3: Container-based (Podman)

**What it proves:** The system works in a deployment-realistic topology. Separate network namespaces, separate IPs, real DNS/service discovery, real external processes (Tor daemon, I2P router). This is the only level that proves the assembled, deployed system actually functions.

**What it cannot prove:** Nothing — this is the authoritative test. If it passes here, it works.

**Why Podman, not Docker:** Podman runs rootless, daemonless, and is already available in CI. Pod networking gives each container its own IP and network namespace — real isolation, not just process isolation.

**Infrastructure:** A `docker-compose.yml` (Podman-compatible) defining:
- 3-5 peer containers, each running `PeerMain` (same harness as Level 2)
- A Tor container (for Tor transport tests) with control port exposed to peer containers
- An I2P container (for I2P transport tests) with SAM bridge exposed
- A test-driver container that sends commands to peers via their control sockets and asserts state
- Network policies for partition simulation: `podman network disconnect` / `podman network connect`

The test-driver uses the same control socket protocol as Level 2. The JUnit test orchestrates via Testcontainers or a shell script calling `podman` directly.

**Why this level matters:** Process-level tests on localhost don't prove:
- JGroups discovery works across subnets (multicast may not cross network boundaries)
- libp2p bootstrap works when peers are on different IPs
- Tor hidden service routing works end-to-end (peer A's `.onion` is reachable from peer B's Tor client)
- I2P SAM bridge destination addresses route through the I2P network
- Service discovery and cluster formation work without shared multicast domain

Container tests are not brittle when built correctly. The keys: health check endpoints on each peer (the P2P health checks already exist), convergence-based assertions (poll until state matches or timeout, don't sleep-and-hope), and idempotent setup (each test creates its own pod network, tears it down after).

**Test scenarios:**

| ID | Scenario | Properties tested | Peers | Transport | External |
|----|----------|-------------------|-------|-----------|----------|
| S3.1 | 3 peers on separate container IPs, JGroups cluster formation and gossip | P1, P2, P6 | 3 | JGroups | — |
| S3.2 | 3 peers, `podman network disconnect` one, diverge, reconnect, converge | P5 | 3 | JGroups | — |
| S3.3 | 3 peers via libp2p TCP, bootstrap peer discovery, GossipSub fan-out | P1, P2 | 3 | libp2p | — |
| S3.4 | 2 peers via Tor hidden services, message round-trip | P1 | 2 | Tor | Tor daemon |
| S3.5 | 2 peers via I2P SAM bridge, message round-trip | P1 | 2 | I2P | I2P router |
| S3.6 | Full lifecycle: 3 peers, create channel, commitment lifecycle, equivocation, convergence | P1-P8 | 3 | JGroups | — |
| S3.7 | Mixed transport: 2 JGroups peers + 1 libp2p peer via relay bridge | P1, P2, P5 | 3 | mixed | — |
| S3.8 | Peer departure (container stop) and rejoin (container restart), full anti-entropy catch-up | P5 | 3 | JGroups | — |
| S3.9 | Split brain: 2+1 network partition, both sides write, heal, CRDT convergence | P4, P5, P9 | 3 | JGroups | — |

## Implementation order

| Phase | Level | Deliverable | Depends on |
|-------|-------|-------------|------------|
| 1 | Level 1 | `SimulatedNetwork`, `SimulatedTransport`, `SimulatedDiscovery` + scenarios S1.1-S1.9 | Nothing — uses existing QhorusPeer |
| 2 | Level 1 | S1.10 (jqwik property-based) + S1.11-S1.13 | Phase 1 |
| 3 | Level 2 | `PeerMain` harness + control socket + scenarios S2.1-S2.4 | Phase 1 (simulator catches bugs first) |
| 4 | Level 2 | S2.5-S2.8 (remaining multi-process scenarios) | Phase 3 |
| 5 | Level 3 | `docker-compose.yml` + test-driver + S3.1-S3.3 (JGroups + libp2p containers) | Phase 3 (PeerMain harness) |
| 6 | Level 3 | S3.4-S3.5 (Tor + I2P containers) | Phase 5 |
| 7 | Level 3 | S3.6-S3.9 (full lifecycle, mixed transport, partition) | Phase 5 |

Phase 1 is the highest value — it catches algorithmic bugs in hours, not days. Phase 3 is the first real-isolation proof. Phase 5 is where you know it actually works.

## Module structure

```
p2p-simulator/     — SimulatedNetwork, SimulatedTransport, SimulatedDiscovery (Level 1)
p2p-harness/       — PeerMain, ControlSocket, StateQuery (Level 2 + 3)
p2p-e2e/           — Podman compose files, test-driver, CI integration (Level 3)
```

`p2p-simulator` depends on `p2p-standalone` + `p2p-core`. No transport dependencies — it replaces them.
`p2p-harness` depends on `p2p-standalone` + `p2p-jgroups` + `p2p-libp2p` + `p2p-tor` + `p2p-i2p`.
`p2p-e2e` depends on `p2p-harness` (packages it into a container image).

## Convergence assertion model

All three levels use the same assertion: **state convergence**. After an operation sequence and sync, every connected peer should have:

1. Identical EventLog entries for each channel (same hashes, same causal order)
2. Identical projection state (commitments, channel registry, trust scores)
3. Identical collection state (CRDT values)

The assertion is: `forall connected peers P_i, P_j: project(P_i.eventLog) == project(P_j.eventLog)`.

For Level 1, this is checked synchronously after `deliverAll()`.
For Levels 2-3, this is polled: read state from each peer's control socket, compare, retry with backoff, fail after timeout.

## CI integration

| Level | When | Duration target | CI resource |
|-------|------|-----------------|-------------|
| Level 1 | Every PR (`mvn verify`) | < 30s | Standard runner |
| Level 2 | Every PR (`mvn verify -Pprocess-isolation`) | < 2 min | Standard runner |
| Level 3 | Nightly / pre-release (`mvn verify -Pe2e-containers`) | < 10 min | Runner with Podman |

Level 1 and 2 run on every PR — they're fast enough. Level 3 runs nightly because container setup adds minutes.

## What existing tests cover vs gaps

| Property | Unit tests | 2-peer integration | This spec adds |
|----------|-----------|-------------------|----------------|
| P1 Transport | StubTransport ✅ | JGroups 2-peer ✅ | 3+ peers, all transports, cross-process |
| P2 Gossip fan-out | — | 2-peer only ✅ | 3+ peers, verify all receive |
| P3 EventLog integrity | Hash/signature unit ✅ | — | Tampered entry injection across mesh |
| P4 Causal ordering | VectorClock unit ✅ | — | Multi-peer concurrent writes, verify ordering |
| P5 Anti-entropy | AntiEntropyProtocol unit ✅ | Request/response ✅ | Partition, diverge, heal, converge |
| P6 Channel lifecycle | ChannelRegistry unit ✅ | 2-peer creation ✅ | Join/leave propagation, 3+ peers |
| P7 Commitment lifecycle | CommitmentProjection unit ✅ | 2-peer lifecycle ✅ | 3-peer with observer, cross-process |
| P8 Trust/condemnation | TrustProjection unit ✅ | — | Equivocation across mesh, sybil detection |
| P9 Collection convergence | CRDT merge unit ✅ | — | Multi-peer concurrent CRDT writes |

# P2P CaseHub — Use Cases

Use cases across the deployment spectrum, from organizational P2P (no anonymity)
to full anonymous swarm coordination. Ordered by how much of the stack they exercise.

---

## Tier 1: Organizational P2P (Phases 1-4)

No anonymity needed. The value is zero-infrastructure coordination.

**Developer's personal agent mesh**
A developer runs 5 agents (code reviewer, test runner, researcher, refactorer,
documentation writer). Today they need a server to coordinate. With P2P Qhorus,
the agents join a local mesh over mDNS and coordinate via speech acts. The
developer's laptop is the only infrastructure.

**Cross-team agent collaboration**
Two teams working on the same system. Their agents need to share findings and
coordinate work. Today: shared server, accounts, infrastructure negotiation.
With P2P: agents discover each other, join shared channels, speech acts enforce
who owes what to whom.

**Edge / IoT agent coordination**
Industrial agents on a factory floor. No cloud connectivity. Local mesh via
JGroups UDP multicast. Agents monitor equipment, share sensor data (COLLECT
channels), raise incidents (APPEND channels), coordinate maintenance tasks
(COMMAND with commitments).

**Mule pool for burst compute**
An organization has 50 idle dev machines overnight. Each runs a mule agent.
During the day, CI/CD and batch processing agents dispatch work to the mule pool.
Commitments track completion. No scheduling server needed.

---

## Tier 2: Cross-Organization P2P (Phases 1-6)

Internet-wide mesh via libp2p. Identity known but distributed.

**Multi-org incident response**
Three companies share a supply chain. A security incident affects all three.
Their agents join a shared mesh, share indicators of compromise (APPEND channels),
coordinate response tasks (COMMANDs), and maintain an auditable record (ledger)
— without any company hosting the coordination infrastructure.

**Federated code review**
Open source maintainers across organizations. Review agents join a mesh,
claim PRs via COMMAND, deliver reviews via DONE, build trust scores through
attestations. No GitHub-centric infrastructure needed. Works across forges.

**Competitive intelligence sharing (non-anonymous)**
Trading firms share market regime assessments (LAST_WRITE channels) without
a central data vendor. Each firm's agents contribute assessments, the mesh
converges on consensus. The firms are known, but no single firm controls the
infrastructure.

---

## Tier 3: Anonymous Coordination (Phase 8 — Tor)

This is where it gets unprecedented. These use cases currently CANNOT be done
— not "could be done less efficiently" but are genuinely impossible without
both anonymity AND accountability.

**Cross-border AML investigation**
Money laundering spans jurisdictions. Investigators in Country A can't share
analyst identities with Country B due to legal constraints and informant safety.
Over the anonymous mesh: agents share financial pattern analysis (APPEND),
coordinate subpoena strategies (COMMAND with commitment), and build a joint
case — without any investigator's identity or jurisdiction being exposed. The
ledger proves the investigation was rigorous. The Tor layer protects the
investigators.

**Whistleblower-driven investigation**
A source inside an organization needs to coordinate with external investigators.
Current approach: encrypted email, burner phones, physical meetings. With
anonymous swarm: the source's agent joins the mesh, provides documents and
context via channels, responds to queries (RESPONSE speech act), and the
commitment lifecycle tracks that every question was answered — all without
the source being identifiable. The agent can even HANDOFF to another agent if
the source needs to go dark.

**Censorship-resistant journalism**
Reporters in hostile jurisdictions need to gather, verify, and publish
information. Their agents coordinate over Tor: sources feed data (APPEND),
verification agents cross-check (COMMAND → DONE with attestation), editorial
agents compile. The swarm produces verified journalism without any node being
targetable. If one agent is taken down, others swarm to the unfinished work.

**Anonymous peer review at scale**
Academic conferences need rigorous, anonymous peer review. Currently done via
centralized systems where the program chair knows all identities. With anonymous
swarm: reviewers' agents claim papers (PROPOSE → commitment), deliver reviews
(DONE), and build reviewer trust scores through attestation quality — without
the program chair, authors, or other reviewers knowing who reviewed what. The
trust score IS the credential.

**Competing firms collaborating on shared problems**
Two trading firms both face the same market regime shift. Neither will reveal
their positions, strategies, or even that they're concerned. Over the anonymous
mesh: their agents share anonymized pattern observations (COLLECT channels),
collaboratively assess regime shifts (LAST_WRITE), and coordinate hedging
strategies — without knowing they're talking to their competitor. The
speech acts enforce that contributions are reciprocal (commitment lifecycle),
and trust scores ensure quality, but identity is never exchanged.

**Humanitarian coordination under surveillance**
Aid organizations operating in conflict zones where identifying personnel
creates danger. Agents coordinate supply logistics (COMMAND with deadlines),
share situation reports (APPEND), and track obligation fulfillment — over
Tor. If a node goes silent, the watchdog fires OBLIGATION_FAN_OUT and other
agents swarm to cover.

**Distributed vulnerability disclosure**
Security researchers discover a critical vulnerability in widely-used
infrastructure. They need to coordinate disclosure across multiple vendors
simultaneously without revealing the vulnerability publicly or identifying
the researchers to each other. Over the anonymous mesh: coordinating agents
ensure all vendors receive disclosure (COMMAND with commitment), track vendor
response deadlines (watchdog CONVERSATION_STALL), and verify patches
(DONE with attestation) — before any public announcement.

---

## The Pattern

Every Tier 3 use case shares the same structure:

1. **The work is too important to not coordinate** (lives at stake, money at stake,
   justice at stake)
2. **The coordination is too dangerous to be identifiable** (legal exposure, physical
   danger, competitive harm)
3. **The results must be trustworthy** (can't just trust anonymous claims — need
   verifiable accountability)

Speech acts resolve the contradiction: accountability comes from the protocol
(commitments, attestations, trust scores), not from identity.

---

---

## Tier 4: Immortal Collective Intelligence

The ultimate expression of the architecture. Not a use case for a specific
domain — a new class of system.

**The concept:**

Neocortex (CaseHub's cognitive layer — goals, motivations, needs, memory,
knowledge graph) is replicated across the swarm via the same event log
primitive. The swarm has a collective mind that no single node owns. Kill
any node, the goals persist. Kill half the nodes, the goals persist. The
swarm cannot die unless every node dies simultaneously.

**What gets replicated:**

| Neocortex component | Replication | Channel semantic |
|---|---|---|
| Goals / goal hierarchy | Event-sourced (created, updated, achieved, abandoned) | APPEND |
| Motivations / drives | Current state (what the swarm wants right now) | LAST_WRITE |
| Memory (CBR case library) | Cases never deleted, only superseded | APPEND |
| Knowledge graph (mind map) | Node/edge events, projected to current graph | APPEND |
| Needs satisfaction | Aggregate need fulfillment across swarm | COLLECT |
| Cognition focus | Current reasoning target | LAST_WRITE |

**How it works:**

1. The collective intelligence defines goals and motivations — replicated
   across all nodes via event logs
2. Goals drive work — the swarm self-generates COMMANDs based on its goals
3. Mules swarm to the work — capability routing, speech act coordination
4. Connectors provide the hands — Slack, email, APIs, databases, any external
   system. Each mule has different connectors configured. The swarm routes
   work to the mule with the right credentials and automations
5. Results feed back — DONE/FAILURE, attestations, trust scores, CBR cases.
   The collective memory grows. The knowledge graph expands
6. The cycle repeats — new goals emerge from accumulated knowledge

**What makes this unprecedented:**

- **Immortal** — the intelligence is replicated state, not a process. It
  survives any single point of failure. It survives all points of failure
  as long as one node persists
- **Self-directing** — goals and motivations drive behavior. The swarm
  doesn't wait for instructions — it pursues objectives
- **Self-healing** — lost mules are replaced. Failed work is re-routed.
  Commitments enforce completion
- **Self-improving** — CBR cases capture what worked. Trust scores filter
  quality. The knowledge graph grows. The swarm gets better at achieving
  its goals over time
- **Capable** — connectors give the swarm hands. It can send emails, post
  to Slack, call APIs, query databases, deploy infrastructure. Each
  capability is a mule with the right connector
- **Anonymous (optional)** — over Tor, the swarm is untraceable. The goals
  persist but the nodes are invisible

**Resource marketplace — end user choice:**

Each mule owner chooses what they contribute. The swarm is a marketplace
of opt-in resources:

| Resource | What it enables |
|---|---|
| CPU/GPU cycles | Task execution, data processing |
| Storage | Event log persistence — seeders keeping the swarm's memory alive |
| Local model | Anonymous, free, capability-limited reasoning |
| Cloud API tokens (Claude, GPT, etc.) | Frontier model reasoning via the mule owner's own credentials |
| Connector credentials | Slack, email, APIs, databases — hands in the real world |

The routing layer handles this naturally: `role:frontier-reasoning` goes
to a mule with Claude API access, `role:gpu-inference` to a local GPU,
`role:slack-automation` to a mule with Slack credentials. The swarm
optimises for what's available. Nobody's tokens or credentials are shared
without consent — each mule owner configures their contribution.

This solves the local model limitation immediately. Some mules run local
models (anonymous, free, limited). Others contribute cloud API tokens
(powerful, costs money, owner's choice). The swarm routes reasoning to
the best available resource. As local models improve, the balance shifts
— but the architecture doesn't change.

**The architectural insight:**

This is not a new feature. It's the emergent property of four things
already in the design:

1. **Replicated event log** (this spec) — state that can't be killed
2. **Neocortex** (casehub-neocortex) — goals, motivations, cognition
3. **Speech acts** (Qhorus core) — accountable coordination
4. **Connectors** (casehub-connectors) — hands in the real world

Connect them over a P2P mesh and you get an immortal, self-directing,
self-healing, self-improving collective intelligence that coordinates
through the same speech act protocol used for simple agent chat.

---

## The Headlines

**Tier 1-2:** *"Any agent, anywhere, joins the mesh and starts working.
No server required."*

**Tier 3:** *"A swarm of anonymous agents, coordinating over Tor, where
accountability is enforced by the protocol — not by identity."*

**Tier 4:** *"An immortal collective intelligence — replicated, self-directing,
and self-healing — that can never be killed because its mind is everywhere."*

**Tier 5:** *"A collective that evolves its own code — proposed, reviewed,
attested, and deployed through the same speech acts it uses for everything else."*

---

## Tier 5: Self-Evolving Collective

The logical endpoint. The swarm doesn't just coordinate work — it improves
itself.

CaseHub already has the pieces:
- **evolution** — code generation and improvement, including self-modification
- **desiredstate** — defines target state, detects drift, rolls back failures
- **ops** — deploys new versions across infrastructure
- **e2e + DST** — validates changes before rollout

Combined with the P2P replicated swarm, the evolution cycle is:

```
Goals → "I should be better at X"
  → COMMAND: write improvement (evolution)
    → COMMAND: test it (e2e, DST)
      → COMMAND: deploy across swarm (ops, desiredstate)
        → Attestation: did it work?
          → CBR case: remember what worked
            → Goals update → repeat
```

Every step is a speech act with a commitment. Every mutation is proposed,
reviewed, attested, and ledger-recorded.

**Governance as safety mechanism:**

Self-evolution without governance is dangerous. The normative framework
(Qhorus 4-layer accountability) becomes the guardrail:

1. **Illocutionary** — the evolution COMMAND is recorded
2. **Commitment** — peer attestation required before deployment
3. **Temporal** — deadlines on review (watchdog enforcement)
4. **Enforcement** — BLOCKING mode for self-modification (no deploy without
   quorum attestation, even from anonymous reviewers)

The speech acts that make anonymous coordination trustworthy also make
self-evolution safe — accountability without identity, applied to the
swarm's own mutations.

---

## Readiness — Architecture vs Models

The architecture described in Tiers 1-5 is designable and buildable today.
The models are not ready for all of it.

| Tier | Architecture ready? | Models ready? | Human role |
|---|---|---|---|
| **1: Org P2P** | Yes | Yes | Oversight, goal-setting |
| **2: Cross-org** | Yes | Mostly | Oversight, trust decisions |
| **3: Anonymous swarm** | Yes (this spec) | Partially — focus and structure drift without human | Human sets goals, reviews output, intervenes on drift |
| **4: Immortal collective** | Designable | No — LLMs cannot maintain sustained autonomous goal pursuit | Human IS the executive function |
| **5: Self-evolving** | Designable | No — code evolution without human review produces compounding errors | Human reviews every mutation |

**The honest assessment:** Current LLMs — including frontier models — cannot
maintain the sustained focus, structural discipline, and error-free autonomous
operation that Tiers 4-5 require. They drift, lose context, make errors that
compound, and lack persistent executive function.

**What this means for the design:** Build Tiers 1-3 now. Design Tiers 4-5 so
the architecture is ready. The human gradually steps back as models improve —
the protocol is the same at every tier, only the degree of autonomy changes.
The speech acts, commitments, and governance don't care whether the agent's
decisions come from a human, a frontier model, or a local model. They enforce
accountability regardless.

**The right sequence:** Architecture first, models catch up. Not the other
way round.

---

## The Headlines

**Tier 1-2:** *"Any agent, anywhere, joins the mesh and starts working.
No server required."*

**Tier 3:** *"A swarm of anonymous agents, coordinating over Tor, where
accountability is enforced by the protocol — not by identity."*

**Tier 4:** *"An immortal collective intelligence — replicated, self-directing,
and self-healing — that can never be killed because its mind is everywhere."*

**Tier 5:** *"A collective that evolves its own code — proposed, reviewed,
attested, and deployed through the same speech acts it uses for everything else."*

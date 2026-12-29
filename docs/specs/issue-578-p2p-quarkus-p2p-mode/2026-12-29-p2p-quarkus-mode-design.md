# P2P Phase 4: Quarkus P2P Mode — Design Specification

**Branch:** issue-578-p2p-quarkus-p2p-mode
**Date:** 2026-12-29
**Status:** Draft
**Issue:** casehubio/qhorus#578

---

## 1. Goal

Quarkus apps add `casehub-qhorus-p2p-quarkus` and get P2P channels alongside
their existing PostgreSQL-backed server-mode channels. Same MCP tools, same
REST API, dual topology. The channel creator chooses `SERVER` or `P2P` at
creation time — consumers don't care.

---

## 2. Decisions Summary

| # | Decision | Choice |
|---|----------|--------|
| D1 | Integration architecture | Unified Dispatch SPI in `api` module |
| D2 | Topology model | Dual-mode — single Quarkus app hosts both server and P2P channels |
| D3 | Channel topology declaration | Per-channel flag at creation time (`ChannelTopology.SERVER` / `P2P`) |
| D4 | P2P dispatch path | Bypass — P2P channels use their own dispatch (no DispatchGate, no JPA, no ledger) |
| D5 | Consumer surface | Full — MCP tools and REST API route to both topologies via unified SPI |
| D6 | SPI shape | Decomposed — three focused interfaces (dispatch, lifecycle, query) |
| D7 | Config namespace | `casehub.qhorus.p2p.*` (consistent with existing `casehub.qhorus.*`) |
| D8 | CDI wiring | `@DefaultBean` on server impls, `@Alternative @Priority(1)` on routing impls |

Full decision records with rationale and trade-offs:
`.notes/specs/issue-578-p2p-quarkus-p2p-mode/decisions.md`

---

## 3. Architecture Overview

A new **unified dispatch SPI** in the `api` module makes topology invisible
to consumers. Three interfaces, two implementations each, one routing wrapper.

```
MCP Tool / REST endpoint
         │
         ▼
ChannelDispatchService (routing impl — @Alternative)
    ├── SERVER channel → ServerChannelDispatchService → MessageService → JPA
    └── P2P channel    → P2PChannelDispatchService → QhorusPeer → EventLog → Gossip
```

### Dispatch path separation

Each topology has its own complete stack:

| Concern | Server mode | P2P mode |
|---------|-------------|----------|
| Dispatch | MessageService → JPA | P2PChannel → EventLog → Gossip |
| Protocol enforcement | DispatchGate | P2PProtocolEnforcer |
| Storage | PostgreSQL (JPA entities) | In-memory EventLog |
| Ordering | Global sequence number | Vector clocks (causal) |
| Observation | MessageObserver (WebSocket, Kafka, Webhook) | EventLog listeners / gossip |
| Commitment tracking | CommitmentService + JPA | CommitmentProjection over EventLog |

P2P channels do NOT go through DispatchGate, MessageService, or the JPA
persistence layer. The event log IS the record. Server-mode features
(delivery tracking, MessageObserver push, ledger integration) do not apply
to P2P channels.

### Spec §8 revision

The foundation spec §8 states cluster and P2P modules are "mutually exclusive
on a single node." This is revised: they are **mutually exclusive per channel**.
A single Quarkus node activates both module sets. Each channel routes to its
topology's stack. The `ClusterManager` governs server channels;
`ConsistencyPolicy` governs P2P channels. These operate in separate activation
paths and do not interfere.

---

## 4. Module Structure

### New module

| Module | ArtifactId | Contents |
|--------|------------|----------|
| `p2p-quarkus` | `casehub-qhorus-p2p-quarkus` | CDI producers, routing impls, P2P impls, config mapping, health checks, metrics |

### Changes to existing modules

| Module | Change |
|--------|--------|
| `api` | Add `ChannelTopology` enum, `ChannelDispatchService`, `ChannelLifecycleService`, `ChannelQueryService` interfaces, `ChannelEvent` value type |
| `runtime-core` | `ServerChannelDispatchService`, `ServerChannelLifecycleService`, `ServerChannelQueryService` — `@DefaultBean` wrappers around existing services |
| `runtime` | MCP tools and REST endpoints migrate from direct `MessageService`/`ChannelGateway` injection to unified SPIs |
| `p2p-core` | `ChannelCreatedEvent` gains a `UUID channelId` field. `ChannelRegistry` keyed by UUID alongside name. |
| `p2p-standalone` | `QhorusPeer` gains `channels()` public accessor for the internal `ChannelRegistry`. `Ed25519Identity` gains `fromKeyFile(Path)` for persistent identity loading. |

### Dependency graph for `p2p-quarkus`

```
p2p-quarkus
  ├── api              (SPI interfaces — ChannelDispatchService, etc.)
  ├── p2p-core         (EventLog, projections, clocks, ChannelRegistry)
  ├── p2p-standalone   (QhorusPeer, P2PChannel, P2PProtocolEnforcer)
  ├── p2p-jgroups      (default transport — runtime dependency)
  └── runtime-core     (server impls — for routing wrapper delegation)
```

### P2P-only Quarkus apps

Apps that want P2P without PostgreSQL use `p2p-standalone` with manual CDI
producers. `p2p-quarkus` is the dual-mode integration module — it
intentionally depends on `runtime-core` for the routing wrapper.

---

## 5. SPI Interfaces

All interfaces live in the `api` module (`io.casehub.qhorus.api.dispatch`
package).

### ChannelTopology

```java
public enum ChannelTopology {
    SERVER,
    P2P
}
```

### ChannelEvent

Topology-neutral event type for subscriptions and history queries:

```java
public record ChannelEvent(
    UUID channelId,
    String channelName,
    String sender,
    MessageType type,
    String content,
    String correlationId,
    String target,
    Map<String, String> metadata,
    Instant timestamp
) {}
```

Both implementations map their internal types to `ChannelEvent`:
- Server impl maps from `Message` JPA entity
- P2P impl maps from `EventLogEntry` + `MessagePayload`

### ChannelDispatchService

```java
public interface ChannelDispatchService {

    void dispatch(UUID channelId, MessageType type, String content,
                  String sender, String target, String correlationId,
                  Map<String, String> metadata);

    void subscribe(UUID channelId, Consumer<ChannelEvent> listener);

    void unsubscribe(UUID channelId, Consumer<ChannelEvent> listener);
}
```

### ChannelLifecycleService

```java
public interface ChannelLifecycleService {

    ChannelRef findOrCreate(String name, ChannelSemantic semantic,
                            ChannelTopology topology, ChannelOptions options);

    ChannelRef join(String name);

    void leave(UUID channelId);

    void close(UUID channelId);
}

public record ChannelOptions(
    List<String> allowedWriters,       // ACL — null means open (see note below)
    Map<String, String> metadata       // extensible channel metadata
) {
    public static ChannelOptions defaults() {
        return new ChannelOptions(null, Map.of());
    }
}
```

**Idempotency:** `findOrCreate()` is idempotent — if the channel exists, it
returns the existing `ChannelRef`; if not, it creates it. Server channels use
the existing DB unique constraint. P2P channels use HLC-based conflict
resolution in the ChannelRegistry (spec §4). Callers never need separate
"does it exist?" + "create it" logic.

**`join()` and `leave()` semantics by topology:**

| Method | Server topology | P2P topology |
|--------|----------------|--------------|
| `join(name)` | Looks up channel by name, returns `ChannelRef` (no membership state change) | Begins torrent-style sync for the channel's event log |
| `leave(channelId)` | No-op (server channels don't have per-client membership state) | Stops syncing, removes local event log |
| `close(channelId)` | Archives the channel via `ChannelGateway.closeChannel()` | Posts `CHANNEL_CLOSED` to the mesh control log |

**ACL enforcement by topology:** `allowedWriters` is enforced in server mode
via the existing `DispatchGate` ACL check. In P2P mode, **ACLs are advisory
only** — there is no network-layer write gate preventing peers from posting
entries. The `P2PProtocolEnforcer` checks the ACL locally before dispatch, but
remote peers may bypass it. Enforced P2P write access control requires
per-channel encryption (Phase 5+). The spec acknowledges this limitation.

`findOrCreate()` takes the topology flag. Server channels get a JPA entity.
P2P channels get a ChannelRegistry entry with a generated UUID. Both return
a `ChannelRef` (UUID + slug).

### ChannelQueryService

```java
public interface ChannelQueryService {

    Optional<ChannelRef> resolve(String channelNameOrId);

    ChannelTopology topology(UUID channelId);

    List<ChannelEvent> history(UUID channelId, int limit);

    List<ChannelRef> listChannels(String tenancyId);

    CommitmentState commitmentState(UUID channelId, String commitmentId);
}
```

**Tenancy on `listChannels()`:** Server channels are tenant-scoped — the
`tenancyId` parameter filters JPA results. P2P channels are mesh-scoped
(the mesh IS the tenant per spec §3), so the P2P impl ignores `tenancyId`
and returns all P2P channels. The routing wrapper merges both results. This
follows the `scheduled-service-cross-tenant-stores` protocol — explicit
`tenancyId` parameter, never `CurrentPrincipal`.

`resolve()` replaces the dual-identity resolution currently in MCP tools.
It checks both JPA store (server channels) and P2P ChannelRegistry (P2P
channels). UUID-first parsing, then slug lookup — same dual-identity
protocol, unified across topologies.

**`subscribe()` vs `MessageObserver`:** `ChannelDispatchService.subscribe()`
is a lightweight in-process callback for topology-neutral observation. It
does NOT replace `MessageObserver` (WebSocket, Kafka, Webhook backends),
which remains the server-mode cross-process observation mechanism via
`ChannelGateway` fan-out. For server channels, `subscribe()` registers a
local listener invoked after `MessageService` persistence — it does not
participate in `ChannelGateway.fanOut()` or delivery tracking. For P2P
channels, `subscribe()` delegates to `P2PChannel.subscribeMessages()`.
The two observation mechanisms coexist for server channels; only
`subscribe()` applies for P2P channels.

---

## 6. CDI Wiring

### Server implementations (runtime-core)

```java
@ApplicationScoped
@DefaultBean
public class ServerChannelDispatchService implements ChannelDispatchService {
    @Inject MessageService messageService;
    @Inject ChannelGateway gateway;
    // delegates to existing services
}
```

`@DefaultBean` ensures these are active when no alternative exists (i.e.,
when `p2p-quarkus` is not on the classpath). Existing apps continue to work
without changes.

### Routing implementations (p2p-quarkus)

```java
@ApplicationScoped
@Alternative
@Priority(1)
public class RoutingChannelDispatchService implements ChannelDispatchService {
    @Inject @ServerMode ServerChannelDispatchService serverDispatch;
    @Inject @P2PMode P2PChannelDispatchService p2pDispatch;
    @Inject ChannelTopologyRegistry topologyRegistry;

    @Override
    public void dispatch(UUID channelId, MessageType type, String content,
                         String sender, String target, String correlationId,
                         Map<String, String> metadata) {
        switch (topologyRegistry.topology(channelId)) {
            case SERVER -> serverDispatch.dispatch(channelId, type, content,
                               sender, target, correlationId, metadata);
            case P2P -> p2pDispatch.dispatch(channelId, type, content,
                            sender, target, correlationId, metadata);
        }
    }
}
```

The same pattern applies to `RoutingChannelLifecycleService` and
`RoutingChannelQueryService`.

### CDI qualifiers

```java
@Qualifier @Retention(RUNTIME) @Target({FIELD, PARAMETER, METHOD, TYPE})
public @interface ServerMode {}

@Qualifier @Retention(RUNTIME) @Target({FIELD, PARAMETER, METHOD, TYPE})
public @interface P2PMode {}
```

These are internal to the routing layer. Consumers inject the unqualified
SPI interfaces and get the routing impl automatically.

### Managed QhorusPeer

```java
@ApplicationScoped
public class QhorusPeerProducer {

    @Produces @ApplicationScoped
    QhorusPeer peer(P2PConfig config, PeerIdentity identity,
                    TransportProvider transport, DiscoveryProvider discovery) {
        var peer = QhorusPeer.builder()
            .identity(identity)
            .transport(transport)
            .discovery(discovery)
            .capabilities(config.capabilities().orElse(List.of())
                              .toArray(String[]::new))
            .build();
        peer.start();
        return peer;
    }

    void shutdown(@Disposes QhorusPeer peer) {
        peer.stop();
    }
}
```

**Activation model:** Classpath presence IS the activation gate. Including
`casehub-qhorus-p2p-quarkus` as a dependency means P2P mode is active. There
is no `@IfBuildProperty` gate on the producer — all P2P beans activate
together when the module is on the classpath. Apps that don't want P2P mode
simply don't include the dependency.

The `casehub.qhorus.p2p.enabled` config property is retained in `P2PConfig`
for runtime feature toggling (e.g., disabling gossip in test profiles), but
it is NOT a build-time CDI activation gate. When `enabled=false`, the
`QhorusPeerProducer` creates the peer but does not call `start()` — the bean
exists but the transport is dormant. This avoids the CDI unsatisfied injection
failure that would occur if `@IfBuildProperty` excluded the producer while
routing beans still depended on it.

**Build-time note:** `@IfBuildProperty` is build-time only. Setting config via
Kubernetes runtime env vars does NOT affect build-time conditions. Classpath
presence avoids this foot-gun entirely.

### Transport and Discovery producers

```java
@Produces @ApplicationScoped
TransportProvider transport(P2PConfig config) {
    return switch (config.transport()) {
        case "jgroups" -> JGroupsTransport.withStack(config.jgroups().stack());
        default -> throw new IllegalArgumentException(
            "Unknown transport: " + config.transport());
    };
}

@Produces @ApplicationScoped
DiscoveryProvider discovery(TransportProvider transport) {
    // Auto-derive from transport (existing QhorusPeer.Builder pattern)
    if (transport instanceof JGroupsTransport jgt) {
        return new JGroupsDiscovery(jgt);
    }
    throw new IllegalStateException("Cannot derive discovery for " +
        transport.getClass().getName());
}
```

### PeerIdentity producer

```java
@Produces @ApplicationScoped
PeerIdentity identity(P2PConfig config) {
    if (config.identity().keyPath().isPresent()) {
        return Ed25519Identity.fromKeyFile(Path.of(config.identity().keyPath().get()));
    }
    return Ed25519Identity.generate();
}
```

**Prerequisite:** `Ed25519Identity.fromKeyFile(Path)` must be added to
`p2p-core` (Phase 4 scope). It loads an Ed25519 key pair from a file,
constructs a `KeyPair`, and delegates to the existing `fromKeyPair()`.
The DID is derived from the public key — loading from file recovers the
same DID, which is the correct persistent identity behavior.

Auto-generates a key pair if no key path is configured. Logs the DID on
startup for discoverability.

**Discovery producer note:** The `DiscoveryProvider` CDI producer delegates to
`QhorusPeer.Builder.deriveDiscovery()` to avoid duplicating the transport →
discovery derivation logic. The CDI producer is a thin wrapper.

---

## 7. ChannelTopologyRegistry

In-memory registry that answers "what topology is channel X?" and maps
UUIDs to channel names for P2P dispatch routing.

```java
@ApplicationScoped
public class ChannelTopologyRegistry {

    private final ConcurrentHashMap<UUID, ChannelTopology> topologyMap =
        new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> nameMap =
        new ConcurrentHashMap<>();

    public void register(UUID channelId, String name, ChannelTopology topology) {
        topologyMap.put(channelId, topology);
        nameMap.put(channelId, name);
    }

    public ChannelTopology topology(UUID channelId) {
        ChannelTopology t = topologyMap.get(channelId);
        if (t == null) throw new UnknownChannelException(channelId);
        return t;
    }

    public String channelName(UUID channelId) {
        String name = nameMap.get(channelId);
        if (name == null) throw new UnknownChannelException(channelId);
        return name;
    }

    public boolean isP2P(UUID channelId) {
        return topology(channelId) == ChannelTopology.P2P;
    }
}
```

**UUID→name mapping:** The registry stores both topology and channel name
for every channel. P2P dispatch needs the name to route to `QhorusPeer`
(which uses String channel names internally). Server dispatch needs the
UUID to route to `MessageService` (which uses UUID channel IDs). Both
are available from the registry.

**P2P UUID assignment:** `ChannelCreatedEvent` in `p2p-core` gains a
`UUID channelId` field (Phase 4 prerequisite change). `ChannelRegistry`
generates a UUID at channel creation and stores it alongside the name.
This aligns P2P channels with the server-mode UUID convention.
```

### Population at startup

Two sources:

1. **Server channels:** An `@Observes StartupEvent` handler iterates all
   existing JPA channels (via `CrossTenantChannelStore.listAll()`) and
   registers them as `SERVER`. Follows the startup-event exception isolation
   protocol — per-item try/catch.

2. **P2P channels:** The managed `QhorusPeer`'s `ChannelRegistry` is scanned
   after peer startup. All known P2P channels are registered as `P2P`.

New channels created via `ChannelLifecycleService.create()` are registered
immediately.

---

## 8. Configuration

```java
@ConfigMapping(prefix = "casehub.qhorus.p2p")
public interface P2PConfig {

    @WithDefault("true")
    boolean enabled();

    @WithDefault("jgroups")
    String transport();

    @WithDefault("qhorus-mesh")
    String clusterName();

    Optional<List<String>> capabilities();

    Identity identity();

    JGroups jgroups();

    interface Identity {
        Optional<String> keyPath();
        Optional<String> did();
    }

    interface JGroups {
        @WithDefault("udp")
        String stack();

        Optional<String> bindAddress();

        @WithDefault("0")
        int bindPort();
    }
}
```

### Configuration examples

**Minimal (auto-generated identity, UDP discovery on LAN):**

```properties
casehub.qhorus.p2p.enabled=true
```

**With persistent identity and capabilities:**

```properties
casehub.qhorus.p2p.enabled=true
casehub.qhorus.p2p.cluster-name=dev-mesh
casehub.qhorus.p2p.identity.key-path=/etc/qhorus/peer.key
casehub.qhorus.p2p.capabilities=code-review,test-runner
```

**TCP transport for cloud/Kubernetes:**

```properties
casehub.qhorus.p2p.enabled=true
casehub.qhorus.p2p.jgroups.stack=tcp
casehub.qhorus.p2p.jgroups.bind-address=0.0.0.0
casehub.qhorus.p2p.jgroups.bind-port=7800
```

---

## 9. Health Checks and Metrics

### Health checks

Active when `p2p-quarkus` is on the classpath (classpath = activation gate).

| Check | Type | Healthy when |
|-------|------|--------------|
| `P2PTransportHealth` | Readiness | Peer state is ACTIVE, at least one peer discovered |
| `P2PMeshHealth` | Readiness | Peer state is ACTIVE, event log has recent entries |

Both are readiness checks, not liveness. A stalled gossip mesh or temporary
partition is recoverable — restarting the pod (liveness failure) makes it
worse by losing in-memory state. Readiness stops routing new traffic while
the mesh recovers.

```java
@Readiness
@ApplicationScoped
public class P2PTransportHealth implements HealthCheck {
    @Inject QhorusPeer peer;
    @Inject DiscoveryProvider discovery;

    @Override
    public HealthCheckResponse call() {
        boolean active = peer.state() == PeerState.ACTIVE;
        int peerCount = discovery.activePeers().size();
        return HealthCheckResponse.named("p2p-transport")
            .status(active && peerCount > 0)
            .withData("state", peer.state().name())
            .withData("peers", peerCount)
            .build();
    }
}
```

### Metrics (Micrometer)

| Metric | Type | Description |
|--------|------|-------------|
| `qhorus.p2p.dispatch.count` | Counter | Messages dispatched via P2P channels (tagged by message type) |
| `qhorus.p2p.peers.active` | Gauge | Number of active peers in the mesh |
| `qhorus.p2p.eventlog.entries` | Gauge | Total event log entries across all P2P channels |
| `qhorus.p2p.gossip.latency` | Timer | Time for gossip round-trip propagation |

---

## 10. MCP Tool Migration

Existing `@Tool`-annotated MCP classes inject `MessageService`,
`ChannelService`, and `ChannelGateway` directly. Phase 4 migrates these
injection points to the unified SPIs. The actual MCP tool class names must
be identified during implementation (they may be generated or in consuming
repos like `claudony`).

### Migration table

| Current | Migrates to |
|---------|-------------|
| `MessageService.dispatch(MessageDispatch)` | `ChannelDispatchService.dispatch(...)` |
| `ChannelService.findOrCreateByName(name, semantic)` | `ChannelLifecycleService.findOrCreate(name, semantic, topology, options)` |
| `ChannelService.findByName(name)` | `ChannelQueryService.resolve(name)` |
| `ChannelGateway.initChannel(id, ref)` | Internal to `ServerChannelLifecycleService.findOrCreate()` — calls `initChannel()` as part of server channel creation |
| `resolveChannel(String)` in MCP tools | `ChannelQueryService.resolve(nameOrId)` |
| `MessageService.list(channelId, ...)` | `ChannelQueryService.history(channelId, limit)` |

**`initChannel()` remains for server internals:** `ChannelGateway.initChannel()`
is still called by `ServerChannelLifecycleService.findOrCreate()` and by
non-MCP callers (connector backends, startup recovery). The existing method
and its call sites are unchanged — only MCP/REST callers migrate to the
unified SPI.

### Channel creation in MCP tools

MCP tools that create channels need to know the topology. Options:

1. Default to `SERVER` (backward compatible). P2P channels created via
   explicit `topology=p2p` parameter.
2. Configuration-driven default (`casehub.qhorus.p2p.default-topology`).

Option 1 is the right choice — existing behaviour preserved, P2P is opt-in
per channel.

### REST API

Existing REST endpoints follow the same migration pattern. No new endpoints
needed — P2P channels are accessed through the same REST paths, routed
internally by topology. Channel creation endpoints gain an optional
`topology` query parameter (defaults to `SERVER`).

---

## 11. Testing Strategy

### Unit tests (p2p-quarkus)

| Test class | What it covers |
|------------|---------------|
| `RoutingChannelDispatchServiceTest` | Routes to server or P2P based on topology registry |
| `RoutingChannelLifecycleServiceTest` | Creates server or P2P channel based on topology param |
| `RoutingChannelQueryServiceTest` | Resolves channels from both JPA and P2P registries |
| `ChannelTopologyRegistryTest` | Registration, lookup, unknown channel exception |
| `P2PChannelDispatchServiceTest` | Maps dispatch calls to P2PChannel operations |
| `P2PChannelQueryServiceTest` | Maps history/commitment queries to EventLog projections |
| `QhorusPeerProducerTest` | Peer lifecycle — start/stop, config binding |

### Integration tests (p2p-quarkus)

| Test class | What it covers |
|------------|---------------|
| `DualModeIntegrationTest` | Create both SERVER and P2P channels in one Quarkus app. Dispatch to each, verify isolation — server messages in JPA, P2P messages in EventLog. |
| `MigrationCompatibilityTest` | MCP tools work against unified SPIs for server channels (no regression from migration). |
| `P2PHealthCheckTest` | Health endpoints report P2P transport and mesh status. |
| `TopologyRegistryStartupTest` | Existing JPA channels registered as SERVER at startup. P2P channels registered from ChannelRegistry. |

### What is NOT tested in Phase 4

- Cross-topology correlation (server channel references P2P channel) — out of scope
- Relay bridge adapter (hybrid topology with separate processes) — spec §8, deferred
- Multi-node P2P in Quarkus (tested in Phase 3's standalone integration tests)

---

## 12. Scope Boundaries

### In scope

- `p2p-quarkus` Maven module (CDI producers, routing impls, config, health, metrics)
- Three new SPI interfaces in `api` module
- Server SPI implementations in `runtime-core` (`@DefaultBean`)
- MCP tool migration to unified SPIs
- REST endpoint migration to unified SPIs
- `ChannelTopologyRegistry` for dual-mode routing
- Health checks and Micrometer metrics
- Spec §8 revision (mutually exclusive per channel, not per node)

### Out of scope

- Cross-topology correlation or queries
- Relay bridge adapter (spec §8 — separate design)
- P2P-only Quarkus mode without runtime-core (use p2p-standalone)
- New REST endpoints specific to P2P
- Per-channel encryption (Phase 5+)
- libp2p transport (Phase 6)

---

## References

- `docs/specs/p2p-foundation/2026-12-28-p2p-casehub-foundation-design.md` §3, §8, §9
- `runtime-core/src/main/java/io/casehub/qhorus/runtime/gateway/ChannelGateway.java`
- `p2p-standalone/src/main/java/io/casehub/qhorus/p2p/standalone/QhorusPeer.java`
- `p2p-standalone/src/main/java/io/casehub/qhorus/p2p/standalone/channel/P2PChannel.java`
- `runtime-core/src/main/java/io/casehub/qhorus/runtime/config/QhorusConfig.java` — config namespace
- `docs/protocols/casehub/channel-dual-identity.md` — UUID + slug resolution
- `docs/protocols/casehub/startup-event-handler-exception-isolation.md` — startup loop pattern
- `docs/protocols/casehub/channel-initialised-event-observer-idempotency.md` — idempotent observers
- `docs/protocols/casehub/optional-module-jpa-package-registration.md` — JPA package registration
- `.notes/specs/issue-578-p2p-quarkus-p2p-mode/decisions.md` — D1-D8

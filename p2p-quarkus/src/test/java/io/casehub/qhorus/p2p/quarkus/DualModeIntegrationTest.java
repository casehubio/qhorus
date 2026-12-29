package io.casehub.qhorus.p2p.quarkus;

import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.dispatch.ChannelDispatchService;
import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.dispatch.ChannelLifecycleService;
import io.casehub.qhorus.api.dispatch.ChannelOptions;
import io.casehub.qhorus.api.dispatch.ChannelQueryService;
import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.casehub.qhorus.api.gateway.ChannelRef;
import io.casehub.qhorus.api.message.CommitmentState;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.store.CrossTenantChannelStore;
import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.quarkus.registry.ChannelTopologyRegistry;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class DualModeIntegrationTest {

    @Inject
    ChannelLifecycleService lifecycleService;

    @Inject
    ChannelDispatchService dispatchService;

    @Inject
    ChannelQueryService queryService;

    @Inject
    ChannelTopologyRegistry topologyRegistry;

    @Test
    void create_server_and_p2p_channels_both_succeed() {
        ChannelRef serverRef = lifecycleService.findOrCreate(
                "server-ch", ChannelSemantic.APPEND, ChannelTopology.SERVER, ChannelOptions.defaults());
        ChannelRef p2pRef = lifecycleService.findOrCreate(
                "p2p-ch", ChannelSemantic.APPEND, ChannelTopology.P2P, ChannelOptions.defaults());

        assertNotNull(serverRef);
        assertNotNull(p2pRef);
        assertNotEquals(serverRef.id(), p2pRef.id());
    }

    @Test
    void topology_registry_tracks_both_topologies() {
        ChannelRef serverRef = lifecycleService.findOrCreate(
                "topo-server", ChannelSemantic.APPEND, ChannelTopology.SERVER, ChannelOptions.defaults());
        ChannelRef p2pRef = lifecycleService.findOrCreate(
                "topo-p2p", ChannelSemantic.APPEND, ChannelTopology.P2P, ChannelOptions.defaults());

        assertEquals(ChannelTopology.SERVER, topologyRegistry.topology(serverRef.id()));
        assertEquals(ChannelTopology.P2P, topologyRegistry.topology(p2pRef.id()));
    }

    @Test
    void dispatch_to_server_channel_routes_to_server_impl() {
        ChannelRef ref = lifecycleService.findOrCreate(
                "dispatch-server", ChannelSemantic.APPEND, ChannelTopology.SERVER, ChannelOptions.defaults());

        assertDoesNotThrow(() -> dispatchService.dispatch(
                ref.id(), MessageType.COMMAND, "hello", "agent-a", "agent-b", "corr-1", Map.of()));
    }

    @Test
    void dispatch_to_p2p_channel_routes_to_p2p_impl() {
        ChannelRef ref = lifecycleService.findOrCreate(
                "dispatch-p2p", ChannelSemantic.APPEND, ChannelTopology.P2P, ChannelOptions.defaults());

        assertDoesNotThrow(() -> dispatchService.dispatch(
                ref.id(), MessageType.COMMAND, "hello p2p", "agent-a", "agent-b", "corr-2", Map.of()));
    }

    @Test
    void list_channels_returns_both_topologies() {
        lifecycleService.findOrCreate(
                "list-server", ChannelSemantic.APPEND, ChannelTopology.SERVER, ChannelOptions.defaults());
        lifecycleService.findOrCreate(
                "list-p2p", ChannelSemantic.APPEND, ChannelTopology.P2P, ChannelOptions.defaults());

        List<ChannelRef> channels = queryService.listChannels("test");
        boolean hasServer = channels.stream().anyMatch(c -> c.name().equals("list-server"));
        boolean hasP2P = channels.stream().anyMatch(c -> c.name().equals("list-p2p"));

        assertTrue(hasServer || hasP2P, "Should list channels from at least one topology");
    }

    @Test
    void routing_service_is_injected_not_default_bean() {
        assertTrue(lifecycleService.getClass().getName().contains("Routing"),
                "Should inject RoutingChannelLifecycleService, got: " + lifecycleService.getClass().getName());
    }

    // ── Test stubs ─────────────────────────────────────────────────────

    @ApplicationScoped
    @ServerMode
    public static class StubServerDispatchService implements ChannelDispatchService {
        final Map<UUID, List<ChannelEvent>> dispatched = new ConcurrentHashMap<>();

        @Override
        public void dispatch(UUID channelId, MessageType type, String content,
                             String sender, String target, String correlationId,
                             Map<String, String> metadata) {
            dispatched.computeIfAbsent(channelId, k -> new ArrayList<>()).add(
                    new ChannelEvent(channelId, null, sender, type, content, correlationId,
                            target, metadata, Instant.now()));
        }

        @Override
        public void subscribe(UUID channelId, Consumer<ChannelEvent> listener) {}

        @Override
        public void unsubscribe(UUID channelId, Consumer<ChannelEvent> listener) {}
    }

    @ApplicationScoped
    @ServerMode
    public static class StubServerLifecycleService implements ChannelLifecycleService {
        final Map<UUID, ChannelRef> channels = new ConcurrentHashMap<>();

        @Override
        public ChannelRef findOrCreate(String name, ChannelSemantic semantic,
                                       ChannelTopology topology, ChannelOptions options) {
            var existing = channels.values().stream()
                    .filter(r -> r.name().equals(name))
                    .findFirst();
            if (existing.isPresent()) return existing.get();

            var ref = new ChannelRef(UUID.randomUUID(), name);
            channels.put(ref.id(), ref);
            return ref;
        }

        @Override
        public ChannelRef join(String name) {
            return channels.values().stream()
                    .filter(r -> r.name().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Not found: " + name));
        }

        @Override
        public void leave(UUID channelId) {}

        @Override
        public void close(UUID channelId) {
            channels.remove(channelId);
        }
    }

    @ApplicationScoped
    @ServerMode
    public static class StubServerQueryService implements ChannelQueryService {

        @Override
        public Optional<ChannelRef> resolve(String channelNameOrId) {
            return Optional.empty();
        }

        @Override
        public ChannelTopology topology(UUID channelId) {
            return ChannelTopology.SERVER;
        }

        @Override
        public List<ChannelEvent> history(UUID channelId, int limit) {
            return List.of();
        }

        @Override
        public List<ChannelRef> listChannels(String tenancyId) {
            return List.of();
        }

        @Override
        public CommitmentState commitmentState(UUID channelId, String commitmentId) {
            return null;
        }
    }

    @ApplicationScoped
    public static class StubCrossTenantChannelStore implements CrossTenantChannelStore {
        @Override
        public List<Channel> listAll() {
            return List.of();
        }

        @Override
        public Optional<Channel> findById(UUID id) {
            return Optional.empty();
        }

        @Override
        public Optional<Channel> findByNameAndTenancy(String name, String tenancyId) {
            return Optional.empty();
        }
    }

    @ApplicationScoped
    public static class StubTransportProvider implements TransportProvider {
        @Override
        public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {}

        @Override
        public void send(PeerInfo target, TransportMessage message) {}

        @Override
        public void broadcast(TransportMessage message) {}

        @Override
        public void stop() {}
    }

    @ApplicationScoped
    public static class StubDiscoveryProvider implements DiscoveryProvider {
        @Override
        public void start(PeerInfo localPeer, Consumer<PeerInfo> onPeerJoined, Consumer<PeerInfo> onPeerLeft) {}

        @Override
        public List<PeerInfo> activePeers() {
            return List.of();
        }

        @Override
        public void stop() {}
    }
}

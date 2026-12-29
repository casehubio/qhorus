package io.casehub.qhorus.p2p.quarkus.registry;

import io.casehub.qhorus.api.dispatch.ChannelTopology;
import io.casehub.qhorus.api.dispatch.UnknownChannelException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ChannelTopologyRegistryTest {

    private ChannelTopologyRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new ChannelTopologyRegistry();
    }

    @Test
    void registered_server_channel_returns_server() {
        UUID id = UUID.randomUUID();
        registry.register(id, "server-ch", ChannelTopology.SERVER);
        assertEquals(ChannelTopology.SERVER, registry.topology(id));
    }

    @Test
    void registered_p2p_channel_returns_p2p() {
        UUID id = UUID.randomUUID();
        registry.register(id, "p2p-ch", ChannelTopology.P2P);
        assertEquals(ChannelTopology.P2P, registry.topology(id));
    }

    @Test
    void unknown_channel_throws() {
        assertThrows(UnknownChannelException.class, () -> registry.topology(UUID.randomUUID()));
    }

    @Test
    void isP2P_returns_true_only_for_p2p() {
        UUID serverId = UUID.randomUUID();
        UUID p2pId = UUID.randomUUID();
        registry.register(serverId, "server", ChannelTopology.SERVER);
        registry.register(p2pId, "p2p", ChannelTopology.P2P);
        assertFalse(registry.isP2P(serverId));
        assertTrue(registry.isP2P(p2pId));
    }

    @Test
    void channelName_returns_correct_name() {
        UUID id = UUID.randomUUID();
        registry.register(id, "my-channel", ChannelTopology.SERVER);
        assertEquals("my-channel", registry.channelName(id));
    }

    @Test
    void concurrent_registration_does_not_corrupt_state() throws InterruptedException {
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger errors = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            executor.submit(() -> {
                try {
                    UUID id = UUID.randomUUID();
                    ChannelTopology topo = idx % 2 == 0 ? ChannelTopology.SERVER : ChannelTopology.P2P;
                    registry.register(id, "ch-" + idx, topo);
                    assertEquals(topo, registry.topology(id));
                } catch (Exception e) {
                    errors.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();
        assertEquals(0, errors.get());
    }

    @Test
    void registration_is_idempotent() {
        UUID id = UUID.randomUUID();
        registry.register(id, "ch", ChannelTopology.SERVER);
        registry.register(id, "ch", ChannelTopology.SERVER);
        assertEquals(ChannelTopology.SERVER, registry.topology(id));
    }
}

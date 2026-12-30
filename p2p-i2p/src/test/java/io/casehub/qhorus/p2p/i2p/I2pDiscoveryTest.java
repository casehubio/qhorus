package io.casehub.qhorus.p2p.i2p;

import io.casehub.qhorus.p2p.api.transport.DiscoveryProvider;
import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class I2pDiscoveryTest {

    @Test
    void implementsDiscoveryProvider() {
        I2pTransport transport = I2pTransport.builder().build();
        I2pDiscovery discovery = new I2pDiscovery(transport);
        assertInstanceOf(DiscoveryProvider.class, discovery);
    }

    @Test
    void activePeersEmptyBeforeStart() {
        I2pTransport transport = I2pTransport.builder().build();
        I2pDiscovery discovery = new I2pDiscovery(transport);
        assertTrue(discovery.activePeers().isEmpty());
    }

    @Test
    void bootstrapDestinationsConfigurable() {
        I2pTransport transport = I2pTransport.builder().build();
        String dest1 = "i2p:" + "A".repeat(516);
        String dest2 = "i2p:" + "B".repeat(516);
        I2pDiscovery discovery = new I2pDiscovery(transport, List.of(dest1, dest2));
        assertEquals(2, discovery.bootstrapDestinations().size());
    }
}

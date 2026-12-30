package io.casehub.qhorus.p2p.i2p;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class I2pTransportTest {

    @Test
    void implementsTransportProvider() {
        I2pTransport transport = I2pTransport.builder().build();
        assertInstanceOf(TransportProvider.class, transport);
    }

    @Test
    void builderConfiguresSamParameters() {
        I2pTransport transport = I2pTransport.builder()
                .samHost("10.0.0.1")
                .samPort(7700)
                .tunnelLength(2)
                .build();
        assertEquals("10.0.0.1", transport.samHost());
        assertEquals(7700, transport.samPort());
        assertEquals(2, transport.tunnelLength());
    }

    @Test
    void defaultSamParameters() {
        I2pTransport transport = I2pTransport.builder().build();
        assertEquals("127.0.0.1", transport.samHost());
        assertEquals(7656, transport.samPort());
        assertEquals(3, transport.tunnelLength());
    }

    @Test
    void peerInfoStoresI2pDestinationAddress() {
        String destination = "i2p:AAAA" + "B".repeat(512);
        PeerInfo peer = new PeerInfo("did:key:z6test", destination, 0, List.of("compute"));
        assertTrue(peer.address().startsWith("i2p:"));
        assertEquals(0, peer.port());
    }
}

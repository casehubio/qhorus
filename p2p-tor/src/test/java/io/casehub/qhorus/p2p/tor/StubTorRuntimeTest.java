package io.casehub.qhorus.p2p.tor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StubTorRuntimeTest {

    @Test
    void stubProvidesSocksEndpoint() {
        var stub = new StubTorRuntime();
        assertEquals("127.0.0.1", stub.socksHost());
        assertEquals(19050, stub.socksPort());
    }

    @Test
    void stubProvidesOnionAddress() {
        var stub = new StubTorRuntime();
        assertTrue(stub.onionAddress().endsWith(".onion"));
        assertEquals(56, stub.onionAddress().replace(".onion", "").length());
    }

    @Test
    void stubStartStopIdempotent() {
        var stub = new StubTorRuntime();
        assertDoesNotThrow(() -> {
            stub.start(TorConfig.defaults());
            stub.start(TorConfig.defaults());
            stub.stop();
            stub.stop();
        });
    }

    @Test
    void defaultRuntimeIsExternal() {
        TorConfig config = TorConfig.defaults();
        assertEquals("external", config.runtime());
    }

    @Test
    void defaultOnionPort() {
        TorConfig config = TorConfig.defaults();
        assertEquals(9080, config.onionPort());
    }

    @Test
    void bootstrapPeersParsing() {
        TorConfig config = TorConfig.builder()
                .bootstrapPeers("abc123.onion:9080", "def456.onion:9080")
                .build();
        assertEquals(2, config.bootstrapPeers().size());
        assertEquals("abc123.onion:9080", config.bootstrapPeers().get(0));
    }
}

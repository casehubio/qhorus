package io.casehub.qhorus.p2p.tor.external;

import io.casehub.qhorus.p2p.tor.TorConfig;
import io.casehub.qhorus.p2p.tor.TorRuntime;
import io.casehub.qhorus.p2p.tor.TorTransportException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExternalTorRuntimeTest {

    @Test
    void implementsTorRuntime() {
        ExternalTorRuntime runtime = ExternalTorRuntime.builder().build();
        assertInstanceOf(TorRuntime.class, runtime);
    }

    @Test
    void builderDefaults() {
        ExternalTorRuntime runtime = ExternalTorRuntime.builder().build();
        assertEquals("127.0.0.1", runtime.socksHost());
        assertEquals(9050, runtime.socksPort());
        assertEquals(9051, runtime.configuredControlPort());
        assertEquals(9080, runtime.onionPort());
    }

    @Test
    void builderCustomConfig() {
        ExternalTorRuntime runtime = ExternalTorRuntime.builder()
                .socksHost("10.0.0.1")
                .socksPort(9150)
                .controlPort(9151)
                .onionPort(9090)
                .build();
        assertEquals("10.0.0.1", runtime.socksHost());
        assertEquals(9150, runtime.socksPort());
        assertEquals(9151, runtime.configuredControlPort());
        assertEquals(9090, runtime.onionPort());
    }

    @Test
    void startThrowsWhenTorUnavailable() {
        ExternalTorRuntime runtime = ExternalTorRuntime.builder()
                .controlPort(19999)
                .build();
        TorConfig config = TorConfig.builder().controlPort(19999).build();
        assertThrows(TorTransportException.class, () -> runtime.start(config));
    }

    @Test
    @Tag("tor")
    void startConnectsToControlPort() {
        ExternalTorRuntime runtime = ExternalTorRuntime.builder().build();
        try {
            runtime.start(TorConfig.defaults());
            assertNotNull(runtime.onionAddress());
        } finally {
            runtime.stop();
        }
    }

    @Test
    @Tag("tor")
    void onionAddressFromControlPort() {
        ExternalTorRuntime runtime = ExternalTorRuntime.builder().build();
        try {
            runtime.start(TorConfig.defaults());
            String onion = runtime.onionAddress();
            assertTrue(onion.endsWith(".onion"));
            assertEquals(56, onion.replace(".onion", "").length());
        } finally {
            runtime.stop();
        }
    }
}

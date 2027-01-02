package io.casehub.qhorus.p2p.tor;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class TorTransportTest {

    private StubTorRuntime runtime;
    private TorTransport transport;

    @BeforeEach
    void setUp() {
        runtime = new StubTorRuntime();
        transport = TorTransport.builder().runtime(runtime).build();
    }

    @AfterEach
    void tearDown() {
        transport.stop();
    }

    @Test
    void implementsTransportProvider() {
        assertInstanceOf(TransportProvider.class, transport);
    }

    @Test
    void startInitialisesRuntime() {
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        transport.start(local, msg -> {});
        assertTrue(runtime.isStarted());
    }

    @Test
    void broadcastIsNoOp() {
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        transport.start(local, msg -> {});
        TransportMessage msg = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1, 2, 3}, "did:key:z6local");
        assertDoesNotThrow(() -> transport.broadcast(msg));
    }

    @Test
    void stopCleansUp() {
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        transport.start(local, msg -> {});
        transport.stop();
        assertFalse(runtime.isStarted());
    }

    @Test
    void sendAfterStopIsNoOp() {
        PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
        transport.start(local, msg -> {});
        transport.stop();
        PeerInfo target = new PeerInfo("did:key:z6target", "target.onion", 9080, List.of());
        TransportMessage msg = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1}, "did:key:z6local");
        assertDoesNotThrow(() -> transport.send(target, msg));
    }

    @Test
    void peerInfoStoresOnionAddress() {
        String onion = "abcd" + "e".repeat(52) + ".onion";
        PeerInfo peer = new PeerInfo("did:key:z6test", onion, 9080, List.of("compute"));
        assertTrue(peer.address().endsWith(".onion"));
        assertEquals(9080, peer.port());
    }

    @Test
    void logOutputNeverContainsOnionAddress() {
        var records = new ArrayList<LogRecord>();
        Logger logger = Logger.getLogger(TorTransport.class.getName());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    records.add(record);
                }
            }
            @Override public void flush() {}
            @Override public void close() {}
        };
        logger.addHandler(handler);
        try {
            PeerInfo local = new PeerInfo("did:key:z6local", "local.onion", 9080, List.of());
            transport.start(local, msg -> {});
            PeerInfo target = new PeerInfo("did:key:z6target", "unreachable.onion", 9080, List.of());
            TransportMessage msg = new TransportMessage("GOSSIP_ENVELOPE", new byte[]{1}, "did:key:z6local");
            transport.send(target, msg);
            for (LogRecord record : records) {
                assertFalse(record.getMessage().contains(".onion"),
                        "WARNING+ log must not contain .onion address: " + record.getMessage());
            }
        } finally {
            logger.removeHandler(handler);
        }
    }
}

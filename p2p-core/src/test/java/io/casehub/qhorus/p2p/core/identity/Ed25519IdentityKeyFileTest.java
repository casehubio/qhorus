package io.casehub.qhorus.p2p.core.identity;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class Ed25519IdentityKeyFileTest {

    @Test
    void from_key_file_loads_identity_with_same_did() throws Exception {
        Ed25519Identity provider = new Ed25519Identity();
        PeerIdentity original = provider.generate();
        Path keyFile = Files.createTempFile("test-key", ".key");
        try {
            Ed25519Identity.saveKeyFile(original, keyFile);
            PeerIdentity loaded = Ed25519Identity.fromKeyFile(keyFile);
            assertEquals(original.did(), loaded.did());
        } finally {
            Files.deleteIfExists(keyFile);
        }
    }

    @Test
    void from_key_file_with_missing_path_throws() {
        assertThrows(IOException.class,
            () -> Ed25519Identity.fromKeyFile(Path.of("/nonexistent/key.key")));
    }
}

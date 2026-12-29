package io.casehub.qhorus.p2p.core.identity;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import org.junit.jupiter.api.Test;

import java.security.PublicKey;

import static org.junit.jupiter.api.Assertions.*;

class Ed25519IdentityDidKeyTest {

    @Test
    void generated_did_starts_with_did_key_z6Mk() {
        var identity = new Ed25519Identity();
        PeerIdentity peer = identity.generate();
        assertTrue(peer.did().startsWith("did:key:z6Mk"),
                "W3C Ed25519 did:key starts with z6Mk, got: " + peer.did());
    }

    @Test
    void resolvePublicKey_self_resolves_from_did_key_string() {
        var identity = new Ed25519Identity();
        PeerIdentity peer = identity.generate();

        var freshIdentity = new Ed25519Identity();
        PublicKey resolved = freshIdentity.resolvePublicKey(peer.did());
        assertEquals(peer.keyPair().getPublic(), resolved);
    }

    @Test
    void resolvePublicKey_caches_result() {
        var identity = new Ed25519Identity();
        PeerIdentity peer = identity.generate();

        var freshIdentity = new Ed25519Identity();
        PublicKey first = freshIdentity.resolvePublicKey(peer.did());
        PublicKey second = freshIdentity.resolvePublicKey(peer.did());
        assertSame(first, second, "Second call should return cached key");
    }

    @Test
    void resolvePublicKey_unknown_non_did_key_throws() {
        var identity = new Ed25519Identity();
        assertThrows(IllegalArgumentException.class,
                () -> identity.resolvePublicKey("did:web:example.com"));
    }

    @Test
    void resolvePublicKey_corrupted_did_key_throws() {
        var identity = new Ed25519Identity();
        assertThrows(IllegalArgumentException.class,
                () -> identity.resolvePublicKey("did:key:zINVALID!!!"));
    }

    @Test
    void encode_decode_roundtrip_matches_original_key() {
        var identity = new Ed25519Identity();
        PeerIdentity peer = identity.generate();
        PublicKey original = peer.keyPair().getPublic();

        var freshIdentity = new Ed25519Identity();
        PublicKey resolved = freshIdentity.resolvePublicKey(peer.did());

        assertArrayEquals(original.getEncoded(), resolved.getEncoded());
    }

    @Test
    void two_different_keys_produce_different_dids() {
        var identity = new Ed25519Identity();
        PeerIdentity a = identity.generate();
        PeerIdentity b = identity.generate();
        assertNotEquals(a.did(), b.did());
    }
}

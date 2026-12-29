package io.casehub.qhorus.p2p.core.identity;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class Ed25519Identity implements PeerIdentityProvider {

    private final ConcurrentMap<String, PublicKey> keyStore = new ConcurrentHashMap<>();

    @Override
    public PeerIdentity generate() {
        KeyPair keyPair = generateKeyPair();
        String did = didFromPublicKey(keyPair.getPublic());
        keyStore.put(did, keyPair.getPublic());
        return new PeerIdentity(did, keyPair);
    }

    @Override
    public PeerIdentity fromKeyPair(KeyPair keyPair) {
        String did = didFromPublicKey(keyPair.getPublic());
        keyStore.put(did, keyPair.getPublic());
        return new PeerIdentity(did, keyPair);
    }

    @Override
    public PublicKey resolvePublicKey(String did) {
        PublicKey key = keyStore.get(did);
        if (key == null) {
            throw new IllegalArgumentException("Unknown DID: " + did);
        }
        return key;
    }

    public void registerPublicKey(String did, PublicKey publicKey) {
        keyStore.put(did, publicKey);
    }

    private static String didFromPublicKey(PublicKey publicKey) {
        return "did:key:" + Base64.getUrlEncoder().withoutPadding().encodeToString(publicKey.getEncoded());
    }

    private static KeyPair generateKeyPair() {
        try {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("Ed25519 not available", e);
        }
    }
}

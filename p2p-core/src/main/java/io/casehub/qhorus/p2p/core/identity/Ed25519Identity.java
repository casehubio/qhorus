package io.casehub.qhorus.p2p.core.identity;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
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
        PublicKey cached = keyStore.get(did);
        if (cached != null) {return cached;}

        if (did.startsWith("did:key:z")) {
            try {
                byte[] multicodec = Base58Btc.decode(did.substring("did:key:z".length()));
                if (multicodec.length < 34 || multicodec[0] != (byte) 0xed || multicodec[1] != (byte) 0x01) {
                    throw new IllegalArgumentException("Invalid Ed25519 did:key encoding: " + did);
                }
                byte[] rawKey = new byte[32];
                System.arraycopy(multicodec, 2, rawKey, 0, 32);
                byte[] x509 = new byte[44];
                System.arraycopy(ED25519_OID_PREFIX, 0, x509, 0, 12);
                System.arraycopy(rawKey, 0, x509, 12, 32);
                PublicKey key = KeyFactory.getInstance("Ed25519")
                                          .generatePublic(new X509EncodedKeySpec(x509));
                keyStore.put(did, key);
                return key;
            } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
                throw new IllegalArgumentException("Failed to decode did:key: " + did, e);
            }
        }

        throw new IllegalArgumentException("Unknown DID: " + did);
    }

    public void registerPublicKey(String did, PublicKey publicKey) {
        keyStore.put(did, publicKey);
    }

    private static final byte[] ED25519_OID_PREFIX = {
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
    };

    private static String didFromPublicKey(PublicKey publicKey) {
        byte[] encoded = publicKey.getEncoded();
        byte[] rawKey = new byte[32];
        System.arraycopy(encoded, encoded.length - 32, rawKey, 0, 32);
        byte[] multicodec = new byte[34];
        multicodec[0] = (byte) 0xed;
        multicodec[1] = (byte) 0x01;
        System.arraycopy(rawKey, 0, multicodec, 2, 32);
        return "did:key:z" + Base58Btc.encode(multicodec);
    }

    private static KeyPair generateKeyPair() {
        try {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("Ed25519 not available", e);
        }
    }
}

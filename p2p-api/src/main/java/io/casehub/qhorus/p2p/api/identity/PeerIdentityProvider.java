package io.casehub.qhorus.p2p.api.identity;

import java.security.KeyPair;
import java.security.PublicKey;

public interface PeerIdentityProvider {

    PeerIdentity generate();

    PeerIdentity fromKeyPair(KeyPair keyPair);

    PublicKey resolvePublicKey(String did);
}

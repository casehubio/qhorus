package io.casehub.qhorus.p2p.api.federation;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;

public interface FederationProvider {
    void start(PeerIdentity localAnchor, FederationMessageHandler handler);
    void sendMessage(AnchorEndpoint remoteAnchor, FederationMessage message);
    void stop();
}

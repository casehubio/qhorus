package io.casehub.qhorus.p2p.api.federation;

@FunctionalInterface
public interface FederationMessageHandler {
    void onMessageReceived(FederationMessage message);
}

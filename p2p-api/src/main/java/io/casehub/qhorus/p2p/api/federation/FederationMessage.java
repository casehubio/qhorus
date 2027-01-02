package io.casehub.qhorus.p2p.api.federation;

public record FederationMessage(
        FederationMessageType type,
        byte[] payload,
        String senderDid,
        byte[][] signatures
) {}

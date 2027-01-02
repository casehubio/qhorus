package io.casehub.qhorus.p2p.api.federation;

public record AnchorEndpoint(String anchorDid, byte[] ed25519PublicKey) {}

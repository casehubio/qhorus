package io.casehub.qhorus.p2p.api.transport;

public record TransportMessage(String type, byte[] payload, String senderDid) {
}

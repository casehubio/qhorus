package io.casehub.qhorus.p2p.standalone.message;

import java.time.Instant;

public record P2PMessage(String sender, String eventType, MessagePayload payload, Instant timestamp) {}

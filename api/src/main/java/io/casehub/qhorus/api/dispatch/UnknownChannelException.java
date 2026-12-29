package io.casehub.qhorus.api.dispatch;

import java.util.UUID;

public class UnknownChannelException extends RuntimeException {

    private final UUID channelId;

    public UnknownChannelException(UUID channelId) {
        super("Unknown channel: " + channelId);
        this.channelId = channelId;
    }

    public UUID channelId() {
        return channelId;
    }
}

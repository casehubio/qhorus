package io.casehub.qhorus.p2p.standalone;

public class ChannelNotFoundException extends RuntimeException {

    public ChannelNotFoundException(String channelName) {
        super("Channel not found: " + channelName);
    }
}

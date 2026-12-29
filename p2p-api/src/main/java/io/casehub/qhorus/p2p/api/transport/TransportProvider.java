package io.casehub.qhorus.p2p.api.transport;

import java.util.function.Consumer;

public interface TransportProvider {

    void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler);

    void send(PeerInfo target, TransportMessage message);

    void broadcast(TransportMessage message);

    void stop();
}

package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.transport.TransportMessage;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;

public class MessageDispatcher {

    private static final Logger LOG = Logger.getLogger(MessageDispatcher.class.getName());
    private final Map<String, Consumer<TransportMessage>> handlers = new ConcurrentHashMap<>();

    public void register(String messageType, Consumer<TransportMessage> handler) {
        handlers.put(messageType, handler);
    }

    public void handleIncoming(TransportMessage msg) {
        Consumer<TransportMessage> handler = handlers.get(msg.type());
        if (handler != null) {
            handler.accept(msg);
        } else {
            LOG.warning("Unknown message type: " + msg.type());
        }
    }
}

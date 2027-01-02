package io.casehub.qhorus.p2p.simulator;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class SimulatedTransport implements TransportProvider {

    private final String localDid;
    private Consumer<TransportMessage> messageHandler;
    private final List<TransportMessage> outbox = new ArrayList<>();
    private boolean running;

    public SimulatedTransport(String localDid) {
        this.localDid = localDid;
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {
        this.messageHandler = messageHandler;
        this.running = true;
    }

    @Override
    public void send(PeerInfo target, TransportMessage message) {
        if (running) {
            outbox.add(message);
        }
    }

    @Override
    public void broadcast(TransportMessage message) {
        if (running) {
            outbox.add(message);
        }
    }

    @Override
    public void stop() {
        this.running = false;
        this.messageHandler = null;
    }

    public void deliver(TransportMessage message) {
        if (running && messageHandler != null) {
            messageHandler.accept(message);
        }
    }

    public List<TransportMessage> drainOutbox() {
        var drained = List.copyOf(outbox);
        outbox.clear();
        return drained;
    }

    public List<TransportMessage> outbox() {
        return List.copyOf(outbox);
    }

    public String localDid() {
        return localDid;
    }

    public boolean isRunning() {
        return running;
    }
}

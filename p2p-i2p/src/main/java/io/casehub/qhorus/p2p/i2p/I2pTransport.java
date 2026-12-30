package io.casehub.qhorus.p2p.i2p;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * TransportProvider over I2P via the SAM v3 bridge.
 *
 * <p>Each peer gets an I2P destination (analogous to a .onion address).
 * Communication is routed through multi-hop garlic routing — endpoints
 * are unlinkable. Requires an I2P router running with SAM bridge enabled
 * (default port 7656).
 */
public class I2pTransport implements TransportProvider {

    private static final Logger LOG = Logger.getLogger(I2pTransport.class.getName());

    private final String samHost;
    private final int samPort;
    private final int tunnelLength;

    private volatile String localDestination;
    private volatile Consumer<TransportMessage> messageHandler;
    private volatile Socket samSocket;
    private volatile boolean running;
    private final Map<String, Socket> streams = new ConcurrentHashMap<>();
    private ExecutorService executor;

    private I2pTransport(String samHost, int samPort, int tunnelLength) {
        this.samHost = samHost;
        this.samPort = samPort;
        this.tunnelLength = tunnelLength;
    }

    public static Builder builder() {
        return new Builder();
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {
        this.messageHandler = messageHandler;
        this.running = true;
        this.executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "i2p-transport");
            t.setDaemon(true);
            return t;
        });

        try {
            samSocket = new Socket(samHost, samPort);
            var reader = new BufferedReader(new InputStreamReader(samSocket.getInputStream(), StandardCharsets.UTF_8));
            var writer = samSocket.getOutputStream();

            samCommand(writer, reader, "HELLO VERSION MIN=3.0 MAX=3.3");

            String sessionReply = samCommand(writer, reader,
                    "SESSION CREATE STYLE=STREAM ID=qhorus DESTINATION=TRANSIENT " +
                    "inbound.length=" + tunnelLength + " outbound.length=" + tunnelLength);
            localDestination = extractField(sessionReply, "DESTINATION");

            executor.submit(() -> acceptLoop(reader));
        } catch (IOException e) {
            throw new I2pTransportException("Failed to connect to SAM bridge at " + samHost + ":" + samPort, e);
        }
    }

    @Override
    public void send(PeerInfo target, TransportMessage message) {
        if (!running) return;
        String rawAddress = target.address();
        String destination = rawAddress.startsWith("i2p:") ? rawAddress.substring(4) : rawAddress;
        try {
            Socket stream = streams.computeIfAbsent(target.did(), did -> {
                try {
                    Socket s = new Socket(samHost, samPort);
                    var r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                    var w = s.getOutputStream();
                    samCommand(w, r, "HELLO VERSION MIN=3.0 MAX=3.3");
                    samCommand(w, r, "STREAM CONNECT ID=qhorus DESTINATION=" + destination);
                    return s;
                } catch (IOException e) {
                    throw new I2pTransportException("Failed to connect stream to " + did, e);
                }
            });
            byte[] payload = message.payload();
            int len = payload.length;
            stream.getOutputStream().write((len + "\n").getBytes(StandardCharsets.UTF_8));
            stream.getOutputStream().write(payload);
            stream.getOutputStream().flush();
        } catch (IOException e) {
            streams.remove(target.did());
            LOG.log(Level.WARNING, "Failed to send to " + target.did(), e);
        }
    }

    @Override
    public void broadcast(TransportMessage message) {
        // I2P has no native broadcast; iterate known peers
        // In practice, GossipSub handles fan-out at the channel level
    }

    @Override
    public void stop() {
        running = false;
        streams.values().forEach(s -> {
            try { s.close(); } catch (IOException ignored) {}
        });
        streams.clear();
        if (samSocket != null) {
            try { samSocket.close(); } catch (IOException ignored) {}
        }
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    public String samHost() {
        return samHost;
    }

    public int samPort() {
        return samPort;
    }

    public int tunnelLength() {
        return tunnelLength;
    }

    public String localDestination() {
        return localDestination;
    }

    private void acceptLoop(BufferedReader reader) {
        while (running) {
            try {
                String line = reader.readLine();
                if (line == null) break;
                if (line.startsWith("STREAM STATUS")) {
                    // incoming stream — handle in a new thread
                }
            } catch (IOException e) {
                if (running) {
                    LOG.log(Level.WARNING, "Accept loop error", e);
                }
            }
        }
    }

    private String samCommand(OutputStream writer, BufferedReader reader, String command) throws IOException {
        writer.write((command + "\n").getBytes(StandardCharsets.UTF_8));
        writer.flush();
        String reply = reader.readLine();
        if (reply == null) {
            throw new IOException("SAM bridge closed connection during: " + command);
        }
        if (reply.contains("RESULT=OK") || reply.contains("RESULT=NOERROR")) {
            return reply;
        }
        throw new IOException("SAM command failed: " + command + " → " + reply);
    }

    private String extractField(String reply, String field) {
        String prefix = field + "=";
        int start = reply.indexOf(prefix);
        if (start < 0) return null;
        start += prefix.length();
        int end = reply.indexOf(' ', start);
        return end < 0 ? reply.substring(start) : reply.substring(start, end);
    }

    public static final class Builder {
        private String samHost = "127.0.0.1";
        private int samPort = 7656;
        private int tunnelLength = 3;

        private Builder() {}

        public Builder samHost(String host) {
            this.samHost = host;
            return this;
        }

        public Builder samPort(int port) {
            this.samPort = port;
            return this;
        }

        public Builder tunnelLength(int length) {
            this.tunnelLength = length;
            return this;
        }

        public I2pTransport build() {
            return new I2pTransport(samHost, samPort, tunnelLength);
        }
    }
}

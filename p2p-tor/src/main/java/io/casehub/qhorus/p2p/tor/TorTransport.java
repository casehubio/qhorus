package io.casehub.qhorus.p2p.tor;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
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

public class TorTransport implements TransportProvider {

    private static final Logger LOG = Logger.getLogger(TorTransport.class.getName());

    private final TorRuntime runtime;
    private final TorConfig config;
    private volatile Consumer<TransportMessage> messageHandler;
    private volatile boolean running;
    private final Map<String, Socket> streams = new ConcurrentHashMap<>();
    private ExecutorService executor;
    private volatile ServerSocket serverSocket;


    private TorTransport(TorRuntime runtime, TorConfig config) {
        this.runtime = runtime;
        this.config = config;
    }

    public static Builder builder() {
        return new Builder();
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {
        this.messageHandler = messageHandler;
        this.running        = true;
        this.executor       = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "tor-transport");
            t.setDaemon(true);
            return t;
        });
        runtime.start(config);

        try {
            serverSocket = new ServerSocket(runtime.onionPort(), 50,
                                            java.net.InetAddress.getByName("127.0.0.1"));
            executor.submit(this::acceptLoop);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Failed to start accept loop on port " + runtime.onionPort(), e);
        }
    }

    @Override
    public void send(PeerInfo target, TransportMessage message) {
        if (!running) {return;}
        try {
            Socket stream = getOrCreateStream(target);
            if (stream == null) {return;}
            byte[]       payload = message.payload();
            int          len     = payload.length;
            OutputStream out     = stream.getOutputStream();
            out.write((len + "\n").getBytes(StandardCharsets.UTF_8));
            out.write(payload);
            out.flush();
        } catch (Exception e) {
            streams.remove(target.did());
            LOG.log(Level.WARNING, "Failed to send to " + target.did(), e);
        }
    }

    @Override
    public void broadcast(TransportMessage message) {
    }

    @Override
    public void stop() {
        running = false;
        if (serverSocket != null) {
            try {serverSocket.close();} catch (IOException ignored) {}
        }
        streams.values().forEach(s -> {
            try {s.close();} catch (IOException ignored) {}
        });
        streams.clear();
        runtime.stop();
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

    public TorRuntime runtime() {
        return runtime;
    }

    private Socket getOrCreateStream(PeerInfo target) {
        Socket existing = streams.get(target.did());
        if (existing != null && !existing.isClosed()) {return existing;}

        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(runtime.socksHost(), runtime.socksPort()), 30_000);
            socks5Connect(s, target.address(), target.port());
            Socket prev = streams.put(target.did(), s);
            if (prev != null) {
                try {prev.close();} catch (IOException ignored) {}
            }
            return s;
        } catch (IOException e) {
            streams.remove(target.did());
            LOG.log(Level.WARNING, "Failed to connect to " + target.did(), e);
            return null;
        }
    }

    static void socks5Connect(Socket socket, String host, int port) throws IOException {
        OutputStream out = socket.getOutputStream();
        InputStream  in  = socket.getInputStream();

        // SOCKS5 greeting: version 5, 1 auth method (no auth)
        out.write(new byte[]{0x05, 0x01, 0x00});
        out.flush();

        byte[] authReply = in.readNBytes(2);
        if (authReply.length < 2 || authReply[0] != 0x05 || authReply[1] != 0x00) {
            throw new IOException("SOCKS5 auth negotiation failed");
        }

        // SOCKS5 CONNECT: version, CONNECT, reserved, domain name type
        byte[] hostBytes = host.getBytes(StandardCharsets.US_ASCII);
        byte[] request   = new byte[4 + 1 + hostBytes.length + 2];
        request[0] = 0x05;
        request[1] = 0x01;
        request[2] = 0x00;
        request[3] = 0x03;
        request[4] = (byte) hostBytes.length;
        System.arraycopy(hostBytes, 0, request, 5, hostBytes.length);
        request[request.length - 2] = (byte) ((port >> 8) & 0xFF);
        request[request.length - 1] = (byte) (port & 0xFF);
        out.write(request);
        out.flush();

        byte[] header = in.readNBytes(4);
        if (header.length < 4 || header[0] != 0x05 || header[1] != 0x00) {
            throw new IOException("SOCKS5 CONNECT failed: reply status " +
                                  (header.length >= 2 ? header[1] : "truncated"));
        }

        // consume the bound address from the reply
        int addrType = header[3] & 0xFF;
        if (addrType == 0x01) {
            in.readNBytes(4 + 2);
        } else if (addrType == 0x03) {
            int len = in.read();
            in.readNBytes(len + 2);
        } else if (addrType == 0x04) {
            in.readNBytes(16 + 2);
        }
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket client = serverSocket.accept();
                executor.submit(() -> handleInbound(client));
            } catch (IOException e) {
                if (running) {
                    LOG.log(Level.WARNING, "Accept loop error", e);
                }
            }
        }
    }

    private void handleInbound(Socket client) {
        try (client) {
            InputStream in     = client.getInputStream();
            var         reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            while (running) {
                String lengthLine = reader.readLine();
                if (lengthLine == null) {break;}
                int    len     = Integer.parseInt(lengthLine.trim());
                byte[] payload = in.readNBytes(len);
                if (payload.length < len) {break;}
                TransportMessage msg = new TransportMessage("GOSSIP_ENVELOPE", payload, "unknown");
                if (messageHandler != null) {
                    messageHandler.accept(msg);
                }
            }
        } catch (Exception e) {
            if (running) {
                LOG.log(Level.FINE, "Inbound connection closed", e);
            }
        }
    }


    public static final class Builder {
        private TorRuntime runtime;
        private TorConfig config = TorConfig.defaults();

        private Builder() {}

        public Builder runtime(TorRuntime runtime) {
            this.runtime = runtime;
            return this;
        }

        public Builder config(TorConfig config) {
            this.config = config;
            return this;
        }

        public TorTransport build() {
            if (runtime == null) throw new IllegalStateException("TorRuntime is required");
            return new TorTransport(runtime, config);
        }
    }
}

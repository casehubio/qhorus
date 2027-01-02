package io.casehub.qhorus.p2p.tor.external;

import io.casehub.qhorus.p2p.tor.TorConfig;
import io.casehub.qhorus.p2p.tor.TorRuntime;
import io.casehub.qhorus.p2p.tor.TorTransportException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.logging.Logger;

public class ExternalTorRuntime implements TorRuntime {

    private static final Logger LOG = Logger.getLogger(ExternalTorRuntime.class.getName());

    private final String socksHost;
    private final int socksPort;
    private final int controlPort;
    private final int onionPort;

    private volatile Socket controlSocket;
    private volatile String onionAddress;

    private ExternalTorRuntime(String socksHost, int socksPort, int controlPort, int onionPort) {
        this.socksHost = socksHost;
        this.socksPort = socksPort;
        this.controlPort = controlPort;
        this.onionPort = onionPort;
    }

    @Override
    public void start(TorConfig config) {
        try {
            controlSocket = new Socket(socksHost, controlPort);
            var reader = new BufferedReader(
                    new InputStreamReader(controlSocket.getInputStream(), StandardCharsets.UTF_8));
            var writer = controlSocket.getOutputStream();

            controlCommand(writer, reader, "AUTHENTICATE \"\"");

            String response = controlCommand(writer, reader,
                                             "ADD_ONION NEW:ED25519-V3 Port=" + onionPort + ",127.0.0.1:" + onionPort);
            onionAddress = extractServiceId(response) + ".onion";
        } catch (IOException e) {
            throw new TorTransportException(
                    "Failed to connect to Tor control port at " + socksHost + ":" + controlPort, e);
        }
    }

    @Override
    public String onionAddress() {
        return onionAddress;
    }

    @Override
    public int onionPort() {
        return onionPort;
    }

    @Override
    public String socksHost() {
        return socksHost;
    }

    @Override
    public int socksPort() {
        return socksPort;
    }

    @Override
    public void stop() {
        if (controlSocket != null) {
            try {
                var writer = controlSocket.getOutputStream();
                var reader = new BufferedReader(
                        new InputStreamReader(controlSocket.getInputStream(), StandardCharsets.UTF_8));
                if (onionAddress != null) {
                    String serviceId = onionAddress.replace(".onion", "");
                    controlCommand(writer, reader, "DEL_ONION " + serviceId);
                }
                controlSocket.close();
            } catch (IOException ignored) {
            }
            controlSocket = null;
            onionAddress = null;
        }
    }

    public int configuredControlPort() {
        return controlPort;
    }

    private String controlCommand(OutputStream writer, BufferedReader reader, String command)
            throws IOException {
        writer.write((command + "\r\n").getBytes(StandardCharsets.UTF_8));
        writer.flush();
        StringBuilder response = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            response.append(line).append("\n");
            if (line.startsWith("250 ")) {
                break;
            } else if (line.startsWith("5")) {
                throw new IOException("Tor control command failed: " + command + " → " + line);
            }
        }
        return response.toString();
    }

    private String extractServiceId(String response) {
        for (String line : response.split("\n")) {
            if (line.startsWith("250-ServiceID=")) {
                return line.substring("250-ServiceID=".length()).trim();
            }
        }
        throw new TorTransportException("No ServiceID in ADD_ONION response: " + response);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String socksHost = "127.0.0.1";
        private int socksPort = 9050;
        private int controlPort = 9051;
        private int onionPort = 9080;

        private Builder() {}

        public Builder socksHost(String host) { this.socksHost = host; return this; }
        public Builder socksPort(int port) { this.socksPort = port; return this; }
        public Builder controlPort(int port) { this.controlPort = port; return this; }
        public Builder onionPort(int port) { this.onionPort = port; return this; }

        public ExternalTorRuntime build() {
            return new ExternalTorRuntime(socksHost, socksPort, controlPort, onionPort);
        }
    }
}

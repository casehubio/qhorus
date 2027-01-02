package io.casehub.qhorus.p2p.tor;

public class StubTorRuntime implements TorRuntime {

    private boolean started = false;

    @Override
    public void start(TorConfig config) {
        started = true;
    }

    @Override
    public String onionAddress() {
        return "stub" + "a".repeat(52) + ".onion";
    }

    @Override
    public int onionPort() {
        return 9080;
    }

    @Override
    public String socksHost() {
        return "127.0.0.1";
    }

    @Override
    public int socksPort() {
        return 19050;
    }

    @Override
    public void stop() {
        started = false;
    }

    public boolean isStarted() {
        return started;
    }
}

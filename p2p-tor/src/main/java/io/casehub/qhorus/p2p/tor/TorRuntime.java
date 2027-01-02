package io.casehub.qhorus.p2p.tor;

public interface TorRuntime {

    void start(TorConfig config);

    String onionAddress();

    int onionPort();

    String socksHost();

    int socksPort();

    void stop();
}

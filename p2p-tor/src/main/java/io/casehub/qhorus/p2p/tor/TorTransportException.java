package io.casehub.qhorus.p2p.tor;

public class TorTransportException extends RuntimeException {

    public TorTransportException(String message, Throwable cause) {
        super(message, cause);
    }

    public TorTransportException(String message) {
        super(message);
    }
}

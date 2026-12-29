package io.casehub.qhorus.p2p.standalone.enforcement;

import io.casehub.qhorus.api.spi.DispatchAdvisory;

import java.util.List;

public class ProtocolViolationException extends RuntimeException {

    private final List<DispatchAdvisory> advisories;

    public ProtocolViolationException(List<DispatchAdvisory> advisories) {
        super("Dispatch blocked by protocol enforcement: " +
                advisories.stream().map(DispatchAdvisory::message).toList());
        this.advisories = List.copyOf(advisories);
    }

    public List<DispatchAdvisory> advisories() {
        return advisories;
    }
}

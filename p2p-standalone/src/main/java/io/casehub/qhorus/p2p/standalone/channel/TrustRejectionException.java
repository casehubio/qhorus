package io.casehub.qhorus.p2p.standalone.channel;

import io.casehub.qhorus.p2p.trust.TrustTier;

public class TrustRejectionException extends RuntimeException {

    private final String obligorDid;
    private final TrustTier obligorTier;
    private final TrustTier requiredTier;

    public TrustRejectionException(String obligorDid, TrustTier obligorTier, TrustTier requiredTier) {
        super("Trust rejection: " + obligorDid + " is " + obligorTier + " but channel requires " + requiredTier);
        this.obligorDid = obligorDid;
        this.obligorTier = obligorTier;
        this.requiredTier = requiredTier;
    }

    public String obligorDid() {
        return obligorDid;
    }

    public TrustTier obligorTier() {
        return obligorTier;
    }

    public TrustTier requiredTier() {
        return requiredTier;
    }
}

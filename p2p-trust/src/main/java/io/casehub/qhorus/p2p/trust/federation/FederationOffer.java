package io.casehub.qhorus.p2p.trust.federation;

import java.util.List;

public record FederationOffer(
        String meshId,
        double discountFactor,
        List<String> anchorDids,
        List<byte[]> anchorPublicKeys,
        long expiryTimestamp,
        List<byte[]> signatures
) {
    public boolean isExpired() {
        return System.currentTimeMillis() > expiryTimestamp;
    }
}

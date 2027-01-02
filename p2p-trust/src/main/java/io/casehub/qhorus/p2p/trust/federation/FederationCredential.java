package io.casehub.qhorus.p2p.trust.federation;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.trust.TrustVector;

import java.util.List;
import java.util.Map;

public record FederationCredential(
        Map<String, Double> scores,
        Map<String, TrustVector> trustVectors,
        int nodeCount,
        double totalTrustMass,
        long timestamp,
        long validityWindowMs,
        MerkleHash chainHead,
        List<VouchedDid> vouchedNewMembers,
        List<byte[]> signerPublicKeys,
        List<byte[]> signatures
) {
    public boolean isSignatureCountValid(int threshold) {
        return signatures.size() >= threshold;
    }

    public boolean isExpired() {
        return System.currentTimeMillis() > timestamp + validityWindowMs;
    }
}

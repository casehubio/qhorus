package io.casehub.qhorus.p2p.trust.federation;

import java.util.List;

public class FederationRecord {

    private final String meshId;
    private double discountFactor;
    private FederationStatus status;
    private FederationCredential latestCredential;
    private List<String> remoteAnchorDids;
    private List<byte[]> remoteAnchorPublicKeys;
    private long gracePeriodStartMs;
    private long suspensionTimestampMs;
    private String suspendingAnchorDid;

    private FederationRecord(String meshId, double discountFactor, FederationStatus status) {
        this.meshId = meshId;
        this.discountFactor = discountFactor;
        this.status = status;
    }

    public static FederationRecord pending(String meshId, double discountFactor) {
        return new FederationRecord(meshId, discountFactor, FederationStatus.PENDING_OWN_VOTE);
    }

    public void transitionTo(FederationStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new IllegalStateException(
                    "Cannot transition from " + status + " to " + target);
        }
        this.status = target;
    }

    public String meshId() { return meshId; }
    public double discountFactor() { return discountFactor; }
    public FederationStatus status() { return status; }
    public FederationCredential latestCredential() { return latestCredential; }
    public List<String> remoteAnchorDids() { return remoteAnchorDids; }
    public List<byte[]> remoteAnchorPublicKeys() { return remoteAnchorPublicKeys; }
    public String syntheticDid() { return "did:mesh:" + meshId; }
    public long gracePeriodStartMs() { return gracePeriodStartMs; }
    public long suspensionTimestampMs() { return suspensionTimestampMs; }
    public String suspendingAnchorDid() { return suspendingAnchorDid; }

    public void setLatestCredential(FederationCredential credential) {
        this.latestCredential = credential;
    }

    public void setRemoteAnchors(List<String> dids, List<byte[]> publicKeys) {
        this.remoteAnchorDids = dids;
        this.remoteAnchorPublicKeys = publicKeys;
    }

    public void zeroDiscountFactor() { this.discountFactor = 0; }

    public void restoreDiscountFactor(double value) { this.discountFactor = value; }

    public void setGracePeriodStart(long timestampMs) { this.gracePeriodStartMs = timestampMs; }

    public void setSuspension(long timestampMs, String anchorDid) {
        this.suspensionTimestampMs = timestampMs;
        this.suspendingAnchorDid = anchorDid;
    }
}

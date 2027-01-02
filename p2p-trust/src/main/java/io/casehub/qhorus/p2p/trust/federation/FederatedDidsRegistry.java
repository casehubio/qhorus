package io.casehub.qhorus.p2p.trust.federation;

import java.util.HashSet;
import java.util.Set;

public class FederatedDidsRegistry {

    private final Set<String> federatedDids = new HashSet<>();
    private final Set<String> locallyActiveDids = new HashSet<>();

    public void addFederatedDid(String did) { federatedDids.add(did); }

    public void addLocallyActiveDid(String did) { locallyActiveDids.add(did); }

    public void clearFederatedDids() { federatedDids.clear(); }

    public Set<String> foreignOnly() {
        var result = new HashSet<>(federatedDids);
        result.removeAll(locallyActiveDids);
        return Set.copyOf(result);
    }

    public Set<String> federatedDids() { return Set.copyOf(federatedDids); }

    public Set<String> locallyActiveDids() { return Set.copyOf(locallyActiveDids); }
}

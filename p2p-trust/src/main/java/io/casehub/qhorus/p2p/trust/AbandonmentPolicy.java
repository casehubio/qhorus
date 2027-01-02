package io.casehub.qhorus.p2p.trust;

import java.util.Comparator;
import java.util.Optional;

public class AbandonmentPolicy {

    public boolean shouldAutoDelegate(DidTrustRecord record, TrustTierConfig config) {
        if (record.interactionCount() == 0) {
            return false;
        }
        return record.trustVector().availability() < config.t1();
    }

    public Optional<String> selectDelegate(TrustState state, String capability,
                                           TrustTierConfig config, String excludeDid) {
        return state.allRecords().entrySet().stream()
                    .filter(e -> !e.getKey().equals(excludeDid))
                    .filter(e -> e.getValue().hasCapability(capability))
                    .filter(e -> e.getValue().forCapability(capability).score() > 0.5)
                    .filter(e -> e.getValue().tier(config).ordinal() >= TrustTier.T1.ordinal())
                    .max(Comparator.comparingDouble(e -> e.getValue().forCapability(capability).score()))
                    .map(java.util.Map.Entry::getKey);
    }
}

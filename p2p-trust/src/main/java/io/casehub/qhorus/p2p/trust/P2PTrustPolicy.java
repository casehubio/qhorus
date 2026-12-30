package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.api.spi.ObligorTrustContext;
import io.casehub.qhorus.api.spi.ObligorTrustPolicy;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class P2PTrustPolicy implements ObligorTrustPolicy {

    private final TrustState trustState;
    private final TrustTierConfig tierConfig;
    private final Map<String, TrustTier> channelTrustFloors = new ConcurrentHashMap<>();
    private final TrustTier defaultFloor;

    public P2PTrustPolicy(TrustState trustState, TrustTierConfig tierConfig, TrustTier defaultFloor) {
        this.trustState = trustState;
        this.tierConfig = tierConfig;
        this.defaultFloor = defaultFloor;
    }


    public TrustState trustState() {
        return trustState;
    }

    public TrustTierConfig tierConfig() {
        return tierConfig;
    }

    public TrustTier floorForChannel(String channelName) {
        return channelTrustFloors.getOrDefault(channelName, defaultFloor);
    }

    public void setChannelTrustFloor(String channelName, TrustTier floor) {
        channelTrustFloors.put(channelName, floor);
    }

    @Override
    public boolean permits(ObligorTrustContext ctx) {
        if (ctx.obligorId() != null && ctx.obligorId().contains(":")
                && !ctx.obligorId().startsWith("did:")) {
            return true;
        }

        String channelName = ctx.channelName();
        TrustTier floor = channelTrustFloors.getOrDefault(channelName, defaultFloor);

        if (floor == TrustTier.T0) return true;

        DidTrustRecord record = trustState.forDid(ctx.obligorId());
        TrustTier obligorTier = record.tier(tierConfig);

        return obligorTier.ordinal() >= floor.ordinal();
    }
}

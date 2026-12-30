package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.api.spi.ObligorTrustContext;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class P2PTrustPolicyTest {

    private final TrustState trustState = new TrustState();
    private final TrustTierConfig config = TrustTierConfig.defaults();

    @Test
    void t0FloorPermitsAnyone() {
        var policy = new P2PTrustPolicy(trustState, config, TrustTier.T0);
        var ctx = new ObligorTrustContext("did:key:zFresh", UUID.randomUUID(), "bounty-board");
        assertThat(policy.permits(ctx)).isTrue();
    }

    @Test
    void t2FloorRejectsT0DID() {
        var policy = new P2PTrustPolicy(trustState, config, TrustTier.T1);
        policy.setChannelTrustFloor("secure-channel", TrustTier.T2);

        var ctx = new ObligorTrustContext("did:key:zFresh", UUID.randomUUID(), "secure-channel");
        assertThat(policy.permits(ctx)).isFalse();
    }

    @Test
    void t2FloorPermitsT2DID() {
        var policy = new P2PTrustPolicy(trustState, config, TrustTier.T1);
        policy.setChannelTrustFloor("secure-channel", TrustTier.T2);

        var record = trustState.forDid("did:key:zEstablished");
        for (var dim : TrustDimension.values()) {
            for (int i = 0; i < 5; i++) {
                record.reputation(dim).recordPositive(1.0);
            }
        }

        var ctx = new ObligorTrustContext("did:key:zEstablished", UUID.randomUUID(), "secure-channel");
        assertThat(policy.permits(ctx)).isTrue();
    }

    @Test
    void systemSenderBypasessTrustGate() {
        var policy = new P2PTrustPolicy(trustState, config, TrustTier.T3);
        var ctx = new ObligorTrustContext("system:watchdog", UUID.randomUUID(), "any-channel");
        assertThat(policy.permits(ctx)).isTrue();
    }

    @Test
    void perChannelOverrideDefaultFloor() {
        var policy = new P2PTrustPolicy(trustState, config, TrustTier.T2);
        policy.setChannelTrustFloor("open-channel", TrustTier.T0);

        var ctx = new ObligorTrustContext("did:key:zFresh", UUID.randomUUID(), "open-channel");
        assertThat(policy.permits(ctx)).isTrue();

        var ctxDefault = new ObligorTrustContext("did:key:zFresh", UUID.randomUUID(), "other-channel");
        assertThat(policy.permits(ctxDefault)).isFalse();
    }
}

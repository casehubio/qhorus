package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AbandonmentPolicyTest {

    private final TrustTierConfig config = TrustTierConfig.defaults();
    private final AbandonmentPolicy policy = new AbandonmentPolicy();

    @Test
    void shouldAutoDelegateWhenAvailabilityBelowThreshold() {
        var record = new DidTrustRecord();
        for (int i = 0; i < 10; i++) {
            record.reputation(TrustDimension.AVAILABILITY).recordNegative(1.0);
        }
        assertThat(policy.shouldAutoDelegate(record, config)).isTrue();
    }

    @Test
    void shouldNotAutoDelegateWhenAvailabilityHealthy() {
        var record = new DidTrustRecord();
        record.reputation(TrustDimension.AVAILABILITY).recordPositive(1.0);
        assertThat(policy.shouldAutoDelegate(record, config)).isFalse();
    }

    @Test
    void shouldNotAutoDelegateForFreshDID() {
        var record = new DidTrustRecord();
        assertThat(policy.shouldAutoDelegate(record, config)).isFalse();
    }

    @Test
    void selectDelegateFindsHighestTrustWithCapability() {
        var state = new TrustState();
        var alice = state.forDid("did:key:zAlice");
        var bob = state.forDid("did:key:zBob");
        var carol = state.forDid("did:key:zCarol");

        for (int i = 0; i < 10; i++) {
            alice.reputation(TrustDimension.COMPETENCE).recordPositive(1.0);
            alice.reputation(TrustDimension.RELIABILITY).recordPositive(1.0);
            alice.forCapability("code-review").recordPositive(1.0);
        }
        for (int i = 0; i < 5; i++) {
            bob.reputation(TrustDimension.COMPETENCE).recordPositive(1.0);
            bob.reputation(TrustDimension.RELIABILITY).recordPositive(1.0);
            bob.forCapability("code-review").recordPositive(1.0);
        }
        for (int i = 0; i < 20; i++) {
            carol.reputation(TrustDimension.COMPETENCE).recordPositive(1.0);
            carol.reputation(TrustDimension.RELIABILITY).recordPositive(1.0);
            carol.forCapability("gpu-inference").recordPositive(1.0);
        }

        var delegate = policy.selectDelegate(state, "code-review", config,
                "did:key:zDisappeared");
        assertThat(delegate).isPresent();
        assertThat(delegate.get()).isEqualTo("did:key:zAlice");
    }

    @Test
    void selectDelegateReturnsEmptyWhenNoCapabilityMatch() {
        var state = new TrustState();
        var alice = state.forDid("did:key:zAlice");
        for (int i = 0; i < 10; i++) {
            alice.forCapability("gpu-inference").recordPositive(1.0);
        }

        var delegate = policy.selectDelegate(state, "code-review", config,
                "did:key:zDisappeared");
        assertThat(delegate).isEmpty();
    }

    @Test
    void selectDelegateExcludesDisappearedDID() {
        var state = new TrustState();
        var alice = state.forDid("did:key:zAlice");
        for (int i = 0; i < 10; i++) {
            alice.reputation(TrustDimension.COMPETENCE).recordPositive(1.0);
            alice.forCapability("code-review").recordPositive(1.0);
        }

        var delegate = policy.selectDelegate(state, "code-review", config,
                "did:key:zAlice");
        assertThat(delegate).isEmpty();
    }

    @Test
    void selectDelegateExcludesLowTrustDIDs() {
        var state = new TrustState();
        var alice = state.forDid("did:key:zAlice");
        alice.forCapability("code-review").recordPositive(0.01);

        var delegate = policy.selectDelegate(state, "code-review", config,
                "did:key:zDisappeared");
        assertThat(delegate).isEmpty();
    }
}

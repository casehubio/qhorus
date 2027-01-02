package io.casehub.qhorus.p2p.trust.federation;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FederationStateTest {

    @Nested
    class ValidTransitions {

        @Test
        void pending_transitions_to_offer_sent_on_vote_pass() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.OFFER_SENT);
            assertThat(record.status()).isEqualTo(FederationStatus.OFFER_SENT);
        }

        @Test
        void offer_sent_transitions_to_active_on_acceptance() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.OFFER_SENT);
            record.transitionTo(FederationStatus.ACTIVE);
            assertThat(record.status()).isEqualTo(FederationStatus.ACTIVE);
        }

        @Test
        void offer_sent_transitions_to_declined() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.OFFER_SENT);
            record.transitionTo(FederationStatus.DECLINED);
            assertThat(record.status()).isEqualTo(FederationStatus.DECLINED);
        }

        @Test
        void active_transitions_to_revoking() {
            var record = activeRecord();
            record.transitionTo(FederationStatus.REVOKING);
            assertThat(record.status()).isEqualTo(FederationStatus.REVOKING);
        }

        @Test
        void revoking_transitions_to_revoked() {
            var record = activeRecord();
            record.transitionTo(FederationStatus.REVOKING);
            record.transitionTo(FederationStatus.REVOKED);
            assertThat(record.status()).isEqualTo(FederationStatus.REVOKED);
        }

        @Test
        void pending_transitions_to_vote_failed() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.VOTE_FAILED);
            assertThat(record.status()).isEqualTo(FederationStatus.VOTE_FAILED);
        }

        @Test
        void active_transitions_to_emergency_suspended() {
            var record = activeRecord();
            record.transitionTo(FederationStatus.EMERGENCY_SUSPENDED);
            assertThat(record.status()).isEqualTo(FederationStatus.EMERGENCY_SUSPENDED);
        }

        @Test
        void emergency_suspended_transitions_to_revoking_on_ratification() {
            var record = activeRecord();
            record.transitionTo(FederationStatus.EMERGENCY_SUSPENDED);
            record.transitionTo(FederationStatus.REVOKING);
            assertThat(record.status()).isEqualTo(FederationStatus.REVOKING);
        }

        @Test
        void emergency_suspended_transitions_to_active_on_rejection() {
            var record = activeRecord();
            record.transitionTo(FederationStatus.EMERGENCY_SUSPENDED);
            record.transitionTo(FederationStatus.ACTIVE);
            assertThat(record.status()).isEqualTo(FederationStatus.ACTIVE);
        }
    }

    @Nested
    class InvalidTransitions {

        @Test
        void pending_cannot_transition_directly_to_active() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            assertThatThrownBy(() -> record.transitionTo(FederationStatus.ACTIVE))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void revoked_cannot_transition_to_any_state() {
            var record = activeRecord();
            record.transitionTo(FederationStatus.REVOKING);
            record.transitionTo(FederationStatus.REVOKED);
            for (FederationStatus target : FederationStatus.values()) {
                if (target == FederationStatus.REVOKED) continue;
                assertThatThrownBy(() -> record.transitionTo(target))
                        .isInstanceOf(IllegalStateException.class);
            }
        }

        @Test
        void declined_is_terminal() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.OFFER_SENT);
            record.transitionTo(FederationStatus.DECLINED);
            assertThatThrownBy(() -> record.transitionTo(FederationStatus.ACTIVE))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void vote_failed_is_terminal() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.VOTE_FAILED);
            assertThatThrownBy(() -> record.transitionTo(FederationStatus.OFFER_SENT))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void offer_sent_cannot_transition_to_revoking() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            record.transitionTo(FederationStatus.OFFER_SENT);
            assertThatThrownBy(() -> record.transitionTo(FederationStatus.REVOKING))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void revoking_cannot_transition_back_to_active() {
            var record = activeRecord();
            record.transitionTo(FederationStatus.REVOKING);
            assertThatThrownBy(() -> record.transitionTo(FederationStatus.ACTIVE))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    class DiscountFactorManagement {

        @Test
        void zero_discount_factor_sets_to_zero() {
            var record = activeRecord();
            record.zeroDiscountFactor();
            assertThat(record.discountFactor()).isEqualTo(0.0);
        }

        @Test
        void restore_discount_factor_sets_to_value() {
            var record = activeRecord();
            record.zeroDiscountFactor();
            record.restoreDiscountFactor(0.3);
            assertThat(record.discountFactor()).isEqualTo(0.3);
        }
    }

    @Nested
    class SyntheticDid {

        @Test
        void synthetic_did_is_deterministic_from_mesh_id() {
            var record = FederationRecord.pending("mesh-beta", 0.3);
            assertThat(record.syntheticDid()).isEqualTo("did:mesh:mesh-beta");
        }

        @Test
        void same_mesh_id_always_produces_same_synthetic_did() {
            var r1 = FederationRecord.pending("abc", 0.1);
            var r2 = FederationRecord.pending("abc", 0.5);
            assertThat(r1.syntheticDid()).isEqualTo(r2.syntheticDid());
        }
    }

    @Nested
    class FederationStateAggregate {

        @Test
        void total_active_discount_factors_sums_active_federations() {
            var state = new FederationState();
            var r1 = FederationRecord.pending("mesh-alpha", 0.15);
            r1.transitionTo(FederationStatus.OFFER_SENT);
            r1.transitionTo(FederationStatus.ACTIVE);
            var r2 = FederationRecord.pending("mesh-beta", 0.20);
            r2.transitionTo(FederationStatus.OFFER_SENT);
            r2.transitionTo(FederationStatus.ACTIVE);
            state.addFederation(r1);
            state.addFederation(r2);
            assertThat(state.totalActiveDiscountFactors()).isCloseTo(0.35, org.assertj.core.data.Offset.offset(1e-9));
        }

        @Test
        void revoked_federation_not_counted_in_active_total() {
            var state = new FederationState();
            var r1 = activeRecord();
            var r2 = FederationRecord.pending("mesh-gamma", 0.10);
            r2.transitionTo(FederationStatus.OFFER_SENT);
            r2.transitionTo(FederationStatus.ACTIVE);
            r2.transitionTo(FederationStatus.REVOKING);
            r2.transitionTo(FederationStatus.REVOKED);
            state.addFederation(r1);
            state.addFederation(r2);
            assertThat(state.totalActiveDiscountFactors()).isEqualTo(0.3);
        }
    }

    private FederationRecord activeRecord() {
        var record = FederationRecord.pending("mesh-beta", 0.3);
        record.transitionTo(FederationStatus.OFFER_SENT);
        record.transitionTo(FederationStatus.ACTIVE);
        return record;
    }
}

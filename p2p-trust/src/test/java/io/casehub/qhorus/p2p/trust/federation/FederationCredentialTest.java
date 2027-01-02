package io.casehub.qhorus.p2p.trust.federation;

import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import io.casehub.qhorus.p2p.trust.TrustVector;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FederationCredentialTest {

    private static final byte[] SIG_A = new byte[64];
    private static final byte[] SIG_B = new byte[64];
    private static final byte[] KEY_A = new byte[32];
    private static final byte[] KEY_B = new byte[32];

    @Test
    void valid_credential_at_signature_threshold_is_accepted() {
        var cred = credential(Map.of("did:key:x", 0.8), 2);
        assertThat(cred.isSignatureCountValid(2)).isTrue();
    }

    @Test
    void credential_below_signature_threshold_is_rejected() {
        var cred = credential(Map.of("did:key:x", 0.8), 1);
        assertThat(cred.isSignatureCountValid(2)).isFalse();
    }

    @Test
    void credential_with_zero_signatures_is_rejected() {
        var cred = credential(Map.of("did:key:x", 0.8), 0);
        assertThat(cred.isSignatureCountValid(2)).isFalse();
    }

    @Test
    void credential_with_expired_validity_window_is_expired() {
        long pastTimestamp = System.currentTimeMillis() - 200_000_000L;
        var cred = new FederationCredential(
                Map.of("did:key:x", 0.8), Map.of(),
                10, 1.0, pastTimestamp, 172_800_000L,
                MerkleHash.genesis(), List.of(),
                List.of(KEY_A, KEY_B), List.of(SIG_A, SIG_B));
        assertThat(cred.isExpired()).isTrue();
    }

    @Test
    void credential_within_validity_window_is_not_expired() {
        var cred = credential(Map.of("did:key:x", 0.8), 2);
        assertThat(cred.isExpired()).isFalse();
    }

    @Test
    void empty_scores_map_is_valid_credential() {
        var cred = credential(Map.of(), 2);
        assertThat(cred.scores()).isEmpty();
        assertThat(cred.isSignatureCountValid(2)).isTrue();
    }

    @Test
    void credential_stores_trust_vectors_for_policy_queries() {
        var vector = new TrustVector(0.8, 0.7, 0.9, 0.6);
        var cred = new FederationCredential(
                Map.of("did:key:x", 0.8),
                Map.of("did:key:x", vector),
                10, 1.0, System.currentTimeMillis(), 172_800_000L,
                MerkleHash.genesis(), List.of(),
                List.of(KEY_A, KEY_B), List.of(SIG_A, SIG_B));
        assertThat(cred.trustVectors().get("did:key:x").integrity()).isEqualTo(0.9);
    }

    @Test
    void federation_offer_expiry_check() {
        var offer = new FederationOffer(
                "mesh-beta", 0.3,
                List.of("did:key:anchor1"), List.of(KEY_A),
                System.currentTimeMillis() + 86_400_000L,
                List.of(SIG_A));
        assertThat(offer.isExpired()).isFalse();

        var expired = new FederationOffer(
                "mesh-beta", 0.3,
                List.of("did:key:anchor1"), List.of(KEY_A),
                1L, List.of(SIG_A));
        assertThat(expired.isExpired()).isTrue();
    }

    @Test
    void federation_credential_push_config_defaults() {
        var config = FederationCredentialPushConfig.defaults();
        assertThat(config.massChangeFraction()).isEqualTo(0.05);
        assertThat(config.topRankThreshold()).isEqualTo(50);
        assertThat(config.minPushIntervalMs()).isEqualTo(86_400_000L);
        assertThat(config.maxForeignDids()).isEqualTo(500);
        assertThat(config.minAnchorWeightCount()).isEqualTo(1);
    }

    private FederationCredential credential(Map<String, Double> scores, int sigCount) {
        var keys = sigCount >= 2 ? List.of(KEY_A, KEY_B) : (sigCount == 1 ? List.of(KEY_A) : List.<byte[]>of());
        var sigs = sigCount >= 2 ? List.of(SIG_A, SIG_B) : (sigCount == 1 ? List.of(SIG_A) : List.<byte[]>of());
        return new FederationCredential(
                scores, Map.of(),
                scores.size(), 1.0,
                System.currentTimeMillis(), 172_800_000L,
                MerkleHash.genesis(), List.of(),
                keys, sigs);
    }
}

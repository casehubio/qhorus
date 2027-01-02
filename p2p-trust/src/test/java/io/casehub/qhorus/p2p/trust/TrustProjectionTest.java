package io.casehub.qhorus.p2p.trust;

import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.log.EventDomain;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.Test;

import java.security.PrivateKey;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TrustProjectionTest {

    private final TrustProjection projection = new TrustProjection();
    private final Ed25519Identity identityProvider = new Ed25519Identity();
    private final PrivateKey signingKey = identityProvider.generate().keyPair().getPrivate();

    @Test
    void fulfilledUpdatesCompetenceAndReliability() {
        var state = applyCommitment("did:key:zAgent", "FULFILLED", "c1|FULFILLED");
        var tv = state.forDid("did:key:zAgent").trustVector();
        assertThat(tv.competence()).isGreaterThan(0.5);
        assertThat(tv.reliability()).isGreaterThan(0.5);
    }

    @Test
    void failedUpdatesCompetenceNegatively() {
        var state = applyCommitment("did:key:zAgent", "FAILED", "c1|FAILED");
        assertThat(state.forDid("did:key:zAgent").trustVector().competence()).isLessThan(0.5);
    }

    @Test
    void expiredUpdatesReliabilityNotCompetence() {
        var state = applyCommitment("did:key:zAgent", "EXPIRED", "c1|EXPIRED");
        var tv = state.forDid("did:key:zAgent").trustVector();
        assertThat(tv.reliability()).isLessThan(0.5);
        assertThat(tv.competence()).isEqualTo(0.5);
    }

    @Test
    void declinedDoesNotPenalize() {
        var state = applyCommitment("did:key:zAgent", "DECLINED", "c1|DECLINED");
        var tv = state.forDid("did:key:zAgent").trustVector();
        assertThat(tv.reliability()).isEqualTo(0.5);
        assertThat(tv.competence()).isEqualTo(0.5);
        assertThat(tv.integrity()).isEqualTo(0.5);
    }

    @Test
    void delegatedPenalizesIntegrity() {
        var state = applyCommitment("did:key:zAgent", "DELEGATED", "c1|DELEGATED");
        assertThat(state.forDid("did:key:zAgent").trustVector().integrity()).isLessThan(0.5);
    }

    @Test
    void freshDIDStartsAtPointFiveAllDimensions() {
        var state = projection.identity();
        var tv = state.forDid("did:key:zNew").trustVector();
        assertThat(tv.competence()).isEqualTo(0.5);
        assertThat(tv.reliability()).isEqualTo(0.5);
        assertThat(tv.integrity()).isEqualTo(0.5);
        assertThat(tv.availability()).isEqualTo(0.5);
    }

    @Test
    void deterministic() {
        var entry = makeEntry("did:key:zA", EventDomain.COMMITMENT, "FULFILLED", "c1|FULFILLED");
        var state1 = projection.apply(projection.identity(), entry);
        var state2 = projection.apply(projection.identity(), entry);
        assertThat(state1.forDid("did:key:zA").trustVector())
            .isEqualTo(state2.forDid("did:key:zA").trustVector());
    }

    @Test
    void attestPositiveBoostsCompetence() {
        var state = projection.identity();
        var entry = makeEntry("did:key:zAttester", EventDomain.METADATA, "ATTEST",
            "did:key:zTarget|code-review|positive");
        state = projection.apply(state, entry);
        assertThat(state.forDid("did:key:zTarget").trustVector().competence()).isGreaterThan(0.5);
    }

    @Test
    void attestNegativeLowersCompetence() {
        var state = projection.identity();
        var entry = makeEntry("did:key:zAttester", EventDomain.METADATA, "ATTEST",
            "did:key:zTarget|code-review|negative");
        state = projection.apply(state, entry);
        assertThat(state.forDid("did:key:zTarget").trustVector().competence()).isLessThan(0.5);
    }

    @Test
    void vouchSeedsTrust() {
        var state = projection.identity();
        var entry = makeEntry("did:key:zVoucher", EventDomain.METADATA, "VOUCH",
            "did:key:zVouchee|code-review|0.85");
        state = projection.apply(state, entry);
        var tv = state.forDid("did:key:zVouchee").trustVector();
        assertThat(tv.competence()).isGreaterThan(0.5);
        assertThat(tv.reliability()).isGreaterThan(0.5);
    }

    @Test
    void nonCommitmentNonMetadataEventsIgnored() {
        var state = projection.identity();
        var entry = makeEntry("did:key:zA", EventDomain.MESSAGE, "QUERY", "hello");
        state = projection.apply(state, entry);
        assertThat(state.forDid("did:key:zA").interactionCount()).isZero();
    }

    @Test
    void vouchTracksRelationship() {
        var penaltyProjection = new TrustProjection(new VouchPolicy(), TrustTierConfig.defaults());
        var state             = penaltyProjection.identity();
        state = penaltyProjection.apply(state, makeEntry("did:key:zVoucher", EventDomain.METADATA, "VOUCH",
                                                         "did:key:zVouchee|code-review|0.85"));
        assertThat(state.vouchersOf("did:key:zVouchee")).containsExactly("did:key:zVoucher");
    }

    @Test
    void voucherPenalizedWhenVoucheeTrustDrops() {
        var penaltyProjection = new TrustProjection(new VouchPolicy(), TrustTierConfig.defaults());
        var state             = penaltyProjection.identity();
        state = penaltyProjection.apply(state, makeEntry("did:key:zVoucher", EventDomain.METADATA, "VOUCH",
                                                         "did:key:zVouchee|code-review|0.1"));

        double before = state.forDid("did:key:zVoucher").trustVector().integrity();

        for (int i = 0; i < 5; i++) {
            state = penaltyProjection.apply(state, makeEntry("did:key:zVouchee", EventDomain.COMMITMENT,
                                                             "FAILED", "c" + i + "|FAILED"));
        }

        assertThat(state.forDid("did:key:zVoucher").trustVector().integrity()).isLessThan(before);
    }

    @Test
    void noPenaltyWhenVoucheeTrustHealthy() {
        var penaltyProjection = new TrustProjection(new VouchPolicy(), TrustTierConfig.defaults());
        var state             = penaltyProjection.identity();
        state = penaltyProjection.apply(state, makeEntry("did:key:zVoucher", EventDomain.METADATA, "VOUCH",
                                                         "did:key:zVouchee|code-review|0.85"));
        state = penaltyProjection.apply(state, makeEntry("did:key:zVouchee", EventDomain.COMMITMENT,
                                                         "FULFILLED", "c1|FULFILLED"));
        assertThat(state.forDid("did:key:zVoucher").trustVector().integrity()).isEqualTo(0.5);
    }

    @Test
    void noPenaltyWithoutVouchPolicy() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("did:key:zVoucher", EventDomain.METADATA, "VOUCH",
                                                  "did:key:zVouchee|code-review|0.1"));
        for (int i = 0; i < 5; i++) {
            state = projection.apply(state, makeEntry("did:key:zVouchee", EventDomain.COMMITMENT,
                                                      "FAILED", "c" + i + "|FAILED"));
        }
        assertThat(state.forDid("did:key:zVoucher").trustVector().integrity()).isEqualTo(0.5);
    }

    @Test
    void multipleVouchersBothPenalized() {
        var penaltyProjection = new TrustProjection(new VouchPolicy(), TrustTierConfig.defaults());
        var state             = penaltyProjection.identity();
        state = penaltyProjection.apply(state, makeEntry("did:key:zV1", EventDomain.METADATA, "VOUCH",
                                                         "did:key:zVouchee|code-review|0.1"));
        state = penaltyProjection.apply(state, makeEntry("did:key:zV2", EventDomain.METADATA, "VOUCH",
                                                         "did:key:zVouchee|code-review|0.1"));

        for (int i = 0; i < 5; i++) {
            state = penaltyProjection.apply(state, makeEntry("did:key:zVouchee", EventDomain.COMMITMENT,
                                                             "FAILED", "c" + i + "|FAILED"));
        }

        assertThat(state.forDid("did:key:zV1").trustVector().integrity()).isLessThan(0.5);
        assertThat(state.forDid("did:key:zV2").trustVector().integrity()).isLessThan(0.5);
    }

    @Test
    void capabilityProofSeedsCompetence() {
        var state = projection.identity();
        var entry = makeEntry("did:key:zProver", EventDomain.METADATA, "CAPABILITY_PROOF",
                              "did:key:zChallenger|code-review");
        state = projection.apply(state, entry);
        var record = state.forDid("did:key:zProver");
        assertThat(record.trustVector().competence()).isGreaterThan(0.5);
        assertThat(record.forCapability("code-review").score()).isGreaterThan(0.5);
    }

    @Test
    void capabilityProofDoesNotAffectOtherDimensions() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("did:key:zProver", EventDomain.METADATA,
                                                  "CAPABILITY_PROOF", "did:key:zChallenger|code-review"));
        var tv = state.forDid("did:key:zProver").trustVector();
        assertThat(tv.reliability()).isEqualTo(0.5);
        assertThat(tv.integrity()).isEqualTo(0.5);
        assertThat(tv.availability()).isEqualTo(0.5);
    }

    @Test
    void capabilityChallengeDoesNotChangeTrust() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("did:key:zChallenger", EventDomain.METADATA,
                                                  "CAPABILITY_CHALLENGE", "did:key:zTarget|code-review"));
        assertThat(state.forDid("did:key:zChallenger").interactionCount()).isZero();
        assertThat(state.forDid("did:key:zTarget").interactionCount()).isZero();
    }

    @Test
    void attestChallengeReducesCompetence() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("did:key:zAttester", EventDomain.METADATA, "ATTEST",
                                                  "did:key:zTarget|code-review|positive"));
        double afterAttest = state.forDid("did:key:zTarget").trustVector().competence();

        state = projection.apply(state, makeEntry("did:key:zDisputer", EventDomain.METADATA,
                                                  "ATTEST_CHALLENGE", "did:key:zTarget|code-review"));
        double afterChallenge = state.forDid("did:key:zTarget").trustVector().competence();
        assertThat(afterChallenge).isLessThan(afterAttest);
    }

    @Test
    void attestChallengeReducesCapabilityCompetence() {
        var state = projection.identity();
        state = projection.apply(state, makeEntry("did:key:zDisputer", EventDomain.METADATA,
                                                  "ATTEST_CHALLENGE", "did:key:zTarget|gpu-inference"));
        assertThat(state.forDid("did:key:zTarget").forCapability("gpu-inference").score()).isLessThan(0.5);
    }


    @Test
    void equivocationProofZeroesIntegrity() {
        String badDid = "did:key:badactor";
        String proofPayload = "{\"equivocatingDid\":\"" + badDid + "\"}";

        var state = projection.identity();
        state = projection.apply(state,
                makeEntry(badDid, EventDomain.COMMITMENT, "FULFILLED", ""));
        assertThat(state.forDid(badDid).trustVector().integrity()).isGreaterThan(0.4);

        state = projection.apply(state,
                makeEntry("did:key:detector", EventDomain.METADATA,
                        "EQUIVOCATION_PROOF", proofPayload));

        assertThat(state.forDid(badDid).trustVector().integrity()).isLessThan(0.001);
    }

    @Test
    void equivocationProofIgnoredForMalformedPayload() {
        var state = projection.identity();
        state = projection.apply(state,
                makeEntry("did:key:detector", EventDomain.METADATA,
                        "EQUIVOCATION_PROOF", "not-json"));
        assertThat(state.forDid("did:key:detector").trustVector().integrity()).isEqualTo(0.5);
    }


    @Test
    void cross_mesh_vouch_records_positive_integrity_on_vouching_peer() {
        var    state      = projection.identity();
        String voucherDid = "did:key:shared-peer";
        state = projection.apply(state, makeEntry(voucherDid, EventDomain.METADATA,
                                                  "CROSS_MESH_VOUCH",
                                                  "{\"offerMeshId\":\"mesh-beta\",\"anchorDids\":[\"did:key:anchor1\"]}"));
        var record = state.forDid(voucherDid);
        assertThat(record).isNotNull();
        assertThat(record.trustVector().integrity()).isGreaterThan(0.5);
    }

    private TrustState applyCommitment(String did, String eventType, String payload) {
        var state = projection.identity();
        return projection.apply(state, makeEntry(did, EventDomain.COMMITMENT, eventType, payload));
    }

    private EventLogEntry makeEntry(String did, EventDomain domain,
                                     String eventType, String payload) {
        return EventLogEntry.create(
            MerkleHash.genesis(),
            VectorClock.of(Map.of(did, 1L)),
            did,
            HybridLogicalClock.of(System.currentTimeMillis(), 0),
            domain, eventType, payload, signingKey);
    }
}

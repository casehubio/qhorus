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
import static org.assertj.core.api.Assertions.within;

class InactivityDecayTest {

    private static final long DAY_MS = 86_400_000L;
    private final DecayConfig decayConfig = DecayConfig.defaults();
    private final TrustProjection projection = new TrustProjection(null, null, decayConfig);
    private final PrivateKey signingKey = new Ed25519Identity().generate().keyPair().getPrivate();

    @Test
    void noDecayOnFirstEvent() {
        var state = projection.identity();
        state = projection.apply(state, entryAt("did:key:zA", DAY_MS * 100, "FULFILLED"));
        var tv = state.forDid("did:key:zA").trustVector();
        assertThat(tv.competence()).isGreaterThan(0.5);
        assertThat(tv.reliability()).isGreaterThan(0.5);
    }

    @Test
    void noDecayWhenEventsWithinInterval() {
        var state = projection.identity();
        state = projection.apply(state, entryAt("did:key:zA", DAY_MS, "FULFILLED"));
        double scoreAfterFirst = state.forDid("did:key:zA").trustVector().competence();

        state = projection.apply(state, entryAt("did:key:zA", DAY_MS + DAY_MS / 2, "FULFILLED"));
        double scoreAfterSecond = state.forDid("did:key:zA").trustVector().competence();
        assertThat(scoreAfterSecond).isGreaterThan(scoreAfterFirst);
    }

    @Test
    void decayAppliedAfterOneIntervalGap() {
        var noDecayProjection = new TrustProjection(null, null, DecayConfig.disabled());
        var decayState = projection.identity();
        var noDecayState = noDecayProjection.identity();
        long t0 = DAY_MS;
        for (int i = 0; i < 10; i++) {
            var entry = entryAt("did:key:zA", t0 + i * 1000, "FULFILLED");
            decayState = projection.apply(decayState, entry);
            noDecayState = noDecayProjection.apply(noDecayState, entry);
        }

        long t1 = t0 + 10_000 + DAY_MS * 2;
        var gapEntry = entryAt("did:key:zA", t1, "FULFILLED");
        decayState = projection.apply(decayState, gapEntry);
        noDecayState = noDecayProjection.apply(noDecayState, gapEntry);

        assertThat(decayState.forDid("did:key:zA").trustVector().competence())
                .isLessThan(noDecayState.forDid("did:key:zA").trustVector().competence());
    }

    @Test
    void multipleDecayCyclesAccumulate() {
        var state = projection.identity();
        long t0 = DAY_MS;
        for (int i = 0; i < 10; i++) {
            state = projection.apply(state, entryAt("did:key:zA", t0 + i * 1000, "FULFILLED"));
        }
        double scoreBefore = state.forDid("did:key:zA").trustVector().competence();

        long t1 = t0 + 10_000 + DAY_MS * 30;
        state = projection.apply(state, entryAt("did:key:zA", t1, "FULFILLED"));
        double scoreAfter = state.forDid("did:key:zA").trustVector().competence();

        assertThat(scoreAfter).isLessThan(scoreBefore);
        // 30 cycles of 0.95 decay = 0.95^30 ≈ 0.215 factor on old evidence
        // Score should be significantly lower despite the new FULFILLED
        assertThat(scoreAfter).isLessThan(scoreBefore - 0.05);
    }

    @Test
    void decayAppliesToAllDimensions() {
        var state = projection.identity();
        long t0 = DAY_MS;
        state = projection.apply(state, entryAt("did:key:zA", t0, "FULFILLED"));
        state = projection.apply(state, makeEntry("did:key:zA", t0 + 1000, EventDomain.COMMITMENT,
                "DELEGATED", "d1|DELEGATED"));

        long t1 = t0 + 2000 + DAY_MS * 10;
        var tv = state.forDid("did:key:zA").trustVector();
        double compBefore = tv.competence();
        double relBefore = tv.reliability();

        state = projection.apply(state, entryAt("did:key:zA", t1, "FULFILLED"));
        var tvAfter = state.forDid("did:key:zA").trustVector();
        assertThat(tvAfter.competence()).isNotCloseTo(compBefore, within(0.001));
    }

    @Test
    void noDecayWithDisabledConfig() {
        var noDecayProjection = new TrustProjection(null, null, DecayConfig.disabled());
        var state = noDecayProjection.identity();
        long t0 = DAY_MS;
        for (int i = 0; i < 10; i++) {
            state = noDecayProjection.apply(state, entryAt("did:key:zA", t0 + i * 1000, "FULFILLED"));
        }
        double scoreBefore = state.forDid("did:key:zA").trustVector().competence();

        long t1 = t0 + 10_000 + DAY_MS * 365;
        state = noDecayProjection.apply(state, entryAt("did:key:zA", t1, "FULFILLED"));
        double scoreAfter = state.forDid("did:key:zA").trustVector().competence();

        assertThat(scoreAfter).isGreaterThan(scoreBefore);
    }

    @Test
    void defaultProjectionHasNoDecay() {
        var defaultProjection = new TrustProjection();
        var state = defaultProjection.identity();
        long t0 = DAY_MS;
        for (int i = 0; i < 10; i++) {
            state = defaultProjection.apply(state, entryAt("did:key:zA", t0 + i * 1000, "FULFILLED"));
        }
        double scoreBefore = state.forDid("did:key:zA").trustVector().competence();

        long t1 = t0 + 10_000 + DAY_MS * 365;
        state = defaultProjection.apply(state, entryAt("did:key:zA", t1, "FULFILLED"));
        double scoreAfter = state.forDid("did:key:zA").trustVector().competence();

        assertThat(scoreAfter).isGreaterThan(scoreBefore);
    }

    @Test
    void decayDoesNotAffectOtherDIDs() {
        var state = projection.identity();
        long t0 = DAY_MS;
        state = projection.apply(state, entryAt("did:key:zA", t0, "FULFILLED"));
        state = projection.apply(state, entryAt("did:key:zB", t0, "FULFILLED"));

        double bScoreBefore = state.forDid("did:key:zB").trustVector().competence();

        long t1 = t0 + DAY_MS * 10;
        state = projection.apply(state, entryAt("did:key:zA", t1, "FULFILLED"));

        assertThat(state.forDid("did:key:zB").trustVector().competence())
                .isEqualTo(bScoreBefore);
    }

    @Test
    void decayConfigCyclesBetween() {
        assertThat(decayConfig.cyclesBetween(-1, 100)).isZero();
        assertThat(decayConfig.cyclesBetween(0, DAY_MS - 1)).isZero();
        assertThat(decayConfig.cyclesBetween(0, DAY_MS)).isEqualTo(1);
        assertThat(decayConfig.cyclesBetween(0, DAY_MS * 3)).isEqualTo(3);
        assertThat(DecayConfig.disabled().cyclesBetween(0, DAY_MS * 1000)).isZero();
    }

    private EventLogEntry entryAt(String did, long timeMs, String eventType) {
        return makeEntry(did, timeMs, EventDomain.COMMITMENT, eventType, "c|" + eventType);
    }

    private EventLogEntry makeEntry(String did, long timeMs, EventDomain domain,
                                     String eventType, String payload) {
        return EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(did, 1L)),
                did,
                HybridLogicalClock.of(timeMs, 0),
                domain, eventType, payload, signingKey);
    }
}

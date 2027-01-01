package io.casehub.qhorus.p2p.trust;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SybilConfigTest {

    @Test
    void defaultsReturnsExpectedValues() {
        var config = SybilConfig.defaults();
        assertThat(config.diversityThreshold()).isEqualTo(0.3);
        assertThat(config.maxEventsPerWindow()).isEqualTo(3);
        assertThat(config.windowMs()).isEqualTo(86_400_000L);
    }

    @Test
    void disabledReturnsExpectedValues() {
        var config = SybilConfig.disabled();
        assertThat(config.diversityThreshold()).isEqualTo(0.0);
        assertThat(config.maxEventsPerWindow()).isEqualTo(Integer.MAX_VALUE);
        assertThat(config.windowMs()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void customValuesPreserved() {
        var config = new SybilConfig(0.5, 10, 3_600_000L);
        assertThat(config.diversityThreshold()).isEqualTo(0.5);
        assertThat(config.maxEventsPerWindow()).isEqualTo(10);
        assertThat(config.windowMs()).isEqualTo(3_600_000L);
    }

    @Test
    void freshRecordHasEmptyCounterpartyState() {
        var record = new DidTrustRecord();
        assertThat(record.uniqueCounterpartyCount()).isZero();
        assertThat(record.totalCounterpartyInteractions()).isZero();
    }

    @Test
    void addCounterpartyIncrementsUniqueAndTotal() {
        var record = new DidTrustRecord();
        record.addCounterparty("did:key:zAlice");
        assertThat(record.uniqueCounterpartyCount()).isEqualTo(1);
        assertThat(record.totalCounterpartyInteractions()).isEqualTo(1);
    }

    @Test
    void sameCounterpartyIncrementsOnlyTotal() {
        var record = new DidTrustRecord();
        record.addCounterparty("did:key:zAlice");
        record.addCounterparty("did:key:zAlice");
        assertThat(record.uniqueCounterpartyCount()).isEqualTo(1);
        assertThat(record.totalCounterpartyInteractions()).isEqualTo(2);
    }

    @Test
    void windowResetClearsCounter() {
        var record = new DidTrustRecord();
        record.resetWindow(1000);
        record.incrementEventsInWindow();
        record.incrementEventsInWindow();
        assertThat(record.eventsInWindow()).isEqualTo(2);
        record.resetWindow(2000);
        assertThat(record.eventsInWindow()).isZero();
        assertThat(record.windowStartMs()).isEqualTo(2000);
    }

}

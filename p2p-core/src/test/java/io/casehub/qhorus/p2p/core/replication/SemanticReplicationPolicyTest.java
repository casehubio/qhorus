package io.casehub.qhorus.p2p.core.replication;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class SemanticReplicationPolicyTest {

    private final SemanticReplicationPolicy policy = new SemanticReplicationPolicy();

    @Test
    void append_maps_to_causal_event_log() {
        var strategy = policy.strategyFor(ChannelSemantic.APPEND);
        assertInstanceOf(AppendReplication.class, strategy);
        assertEquals("causal-event-log", strategy.name());
    }

    @Test
    void last_write_maps_to_lww_register() {
        var strategy = policy.strategyFor(ChannelSemantic.LAST_WRITE);
        assertInstanceOf(LastWriteReplication.class, strategy);
        assertEquals("lww-register", strategy.name());
    }

    @Test
    void collect_maps_to_crdt_set() {
        var strategy = policy.strategyFor(ChannelSemantic.COLLECT);
        assertInstanceOf(CollectReplication.class, strategy);
        assertEquals("crdt-set", strategy.name());
    }

    @Test
    void barrier_maps_to_threshold_vote() {
        var strategy = policy.strategyFor(ChannelSemantic.BARRIER);
        assertInstanceOf(BarrierReplication.class, strategy);
        assertEquals("threshold-vote", strategy.name());
    }

    @Test
    void ephemeral_maps_to_fire_and_forget() {
        var strategy = policy.strategyFor(ChannelSemantic.EPHEMERAL);
        assertInstanceOf(EphemeralReplication.class, strategy);
        assertEquals("fire-and-forget", strategy.name());
    }

    @Test
    void broadcast_maps_to_fire_and_forget() {
        var strategy = policy.strategyFor(ChannelSemantic.BROADCAST);
        assertInstanceOf(EphemeralReplication.class, strategy);
        assertEquals("fire-and-forget", strategy.name());
    }

    @ParameterizedTest
    @EnumSource(ChannelSemantic.class)
    void every_semantic_has_a_strategy(ChannelSemantic semantic) {
        assertNotNull(policy.strategyFor(semantic));
    }
}

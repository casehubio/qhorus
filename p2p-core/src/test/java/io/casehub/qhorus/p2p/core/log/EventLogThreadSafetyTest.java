package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.clock.VectorClock;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventLogThreadSafetyTest {

    private Ed25519Identity identity;
    private EventLog log;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity();
        log = new EventLog(identity);
    }

    @Test
    void concurrent_append_and_causalOrder_does_not_throw() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch latch = new CountDownLatch(100);
        AtomicInteger failures = new AtomicInteger(0);

        for (int i = 0; i < 100; i++) {
            final int seq = i;
            executor.submit(() -> {
                try {
                    PeerIdentity agent = identity.generate();
                    EventLogEntry entry = EventLogEntry.create(
                            MerkleHash.genesis(),
                            VectorClock.of(Map.of(agent.did(), (long) seq)),
                            agent.did(),
                            HybridLogicalClock.of(System.currentTimeMillis(), seq),
                            EventDomain.MESSAGE, "COMMAND", "payload-" + seq,
                            agent.keyPair().getPrivate());
                    log.append(entry);
                } catch (Exception e) {
                    failures.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }

        AtomicInteger readFailures = new AtomicInteger(0);
        Thread reader = Thread.startVirtualThread(() -> {
            for (int i = 0; i < 200; i++) {
                try {
                    log.causalOrder();
                    log.size();
                } catch (Exception e) {
                    readFailures.incrementAndGet();
                }
            }
        });

        latch.await(10, TimeUnit.SECONDS);
        reader.join(5000);
        executor.shutdown();

        assertEquals(0, failures.get(), "No append failures expected");
        assertEquals(0, readFailures.get(), "No read failures expected — concurrent reads must be safe");
        assertEquals(100, log.size());
    }

    @Test
    void concurrent_append_from_multiple_agents_maintains_chain_integrity() throws Exception {
        int agentCount = 10;
        int entriesPerAgent = 5;
        ExecutorService executor = Executors.newFixedThreadPool(agentCount);
        CountDownLatch latch = new CountDownLatch(agentCount);

        for (int a = 0; a < agentCount; a++) {
            PeerIdentity agent = identity.generate();
            executor.submit(() -> {
                try {
                    MerkleHash prevHash = MerkleHash.genesis();
                    for (int seq = 1; seq <= entriesPerAgent; seq++) {
                        EventLogEntry entry = EventLogEntry.create(
                                prevHash,
                                VectorClock.of(Map.of(agent.did(), (long) seq)),
                                agent.did(),
                                HybridLogicalClock.of(1000L + seq, 0),
                                EventDomain.MESSAGE, "COMMAND", "agent-work-" + seq,
                                agent.keyPair().getPrivate());
                        log.append(entry);
                        prevHash = entry.hash();
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertEquals(agentCount * entriesPerAgent, log.size());
    }

    @Test
    void concurrent_append_same_agent_same_previousHash_rejects_second() throws Exception {
        PeerIdentity agent = identity.generate();

        EventLogEntry genesis = EventLogEntry.create(
                MerkleHash.genesis(),
                VectorClock.of(Map.of(agent.did(), 1L)),
                agent.did(),
                HybridLogicalClock.of(1000L, 0),
                EventDomain.MESSAGE, "COMMAND", "first",
                agent.keyPair().getPrivate());
        log.append(genesis);

        int            attempts = 100;
        AtomicInteger  accepted = new AtomicInteger(0);
        AtomicInteger  rejected = new AtomicInteger(0);
        CountDownLatch ready    = new CountDownLatch(attempts);
        CountDownLatch go       = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(attempts);
        for (int i = 0; i < attempts; i++) {
            final int seq = i;
            executor.submit(() -> {
                EventLogEntry entry = EventLogEntry.create(
                        genesis.hash(),
                        VectorClock.of(Map.of(agent.did(), 2L + seq)),
                        agent.did(),
                        HybridLogicalClock.of(2000L + seq, 0),
                        EventDomain.MESSAGE, "COMMAND", "race-" + seq,
                        agent.keyPair().getPrivate());
                ready.countDown();
                try {go.await(5, TimeUnit.SECONDS);} catch (InterruptedException ignored) {}
                AppendResult result = log.append(entry);
                if (result.status() == AppendResult.Status.ACCEPTED) {
                    accepted.incrementAndGet();
                } else {
                    rejected.incrementAndGet();
                }
            });
        }

        ready.await(5, TimeUnit.SECONDS);
        go.countDown();
        executor.shutdown();
        executor.awaitTermination(10, TimeUnit.SECONDS);

        assertEquals(1, accepted.get(),
                     "Exactly one of " + attempts + " concurrent appends with the same previousHash should be accepted");
        assertEquals(attempts - 1, rejected.get());
        assertEquals(2, log.size(), "Genesis + one accepted entry");
    }


    @Test
    void project_during_concurrent_append_produces_consistent_snapshot() throws Exception {
        PeerIdentity agent = identity.generate();
        MerkleHash prevHash = MerkleHash.genesis();
        for (int i = 1; i <= 10; i++) {
            EventLogEntry entry = EventLogEntry.create(
                    prevHash,
                    VectorClock.of(Map.of(agent.did(), (long) i)),
                    agent.did(),
                    HybridLogicalClock.of(1000L + i, 0),
                    EventDomain.MESSAGE, "COMMAND", "initial-" + i,
                    agent.keyPair().getPrivate());
            log.append(entry);
            prevHash = entry.hash();
        }

        ExecutorService executor = Executors.newFixedThreadPool(5);
        CountDownLatch latch = new CountDownLatch(50);

        for (int i = 0; i < 50; i++) {
            final int seq = i + 11;
            executor.submit(() -> {
                try {
                    PeerIdentity newAgent = identity.generate();
                    EventLogEntry entry = EventLogEntry.create(
                            MerkleHash.genesis(),
                            VectorClock.of(Map.of(newAgent.did(), (long) seq)),
                            newAgent.did(),
                            HybridLogicalClock.of(System.currentTimeMillis(), 0),
                            EventDomain.MESSAGE, "COMMAND", "concurrent-" + seq,
                            newAgent.keyPair().getPrivate());
                    log.append(entry);
                } finally {
                    latch.countDown();
                }
            });
        }

        assertDoesNotThrow(() -> {
            for (int i = 0; i < 20; i++) {
                int size = log.project(new CountingProjection());
                assertTrue(size >= 10, "Should see at least the initial entries");
            }
        });

        latch.await(10, TimeUnit.SECONDS);
        executor.shutdown();
    }

    private static class CountingProjection implements EventLogProjection<Integer> {
        @Override
        public Integer identity() {
            return 0;
        }

        @Override
        public Integer apply(Integer state, EventLogEntry entry) {
            return state + 1;
        }
    }
}

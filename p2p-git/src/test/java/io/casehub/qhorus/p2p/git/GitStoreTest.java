package io.casehub.qhorus.p2p.git;

import io.casehub.qhorus.p2p.api.collection.ChangeOrigin;
import io.casehub.qhorus.p2p.api.collection.CollectionConflictException;
import io.casehub.qhorus.p2p.api.collection.CollectionListener;
import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Ed25519Identity;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitStoreTest {

    @TempDir
    Path tempDir;
    private PeerIdentity identity;

    @BeforeEach
    void setUp() {
        identity = new Ed25519Identity().generate();
    }

    @Test
    void put_then_get_returns_value() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.write("key1", "content".getBytes());
        assertThat(store.read("key1")).isEqualTo("content".getBytes());
    }

    @Test
    void delete_then_get_returns_null() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.write("key1", "content".getBytes());
        store.remove("key1");
        assertThat(store.read("key1")).isNull();
    }

    @Test
    void overwrite_returns_latest() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.write("key1", "v1".getBytes());
        store.write("key1", "v2".getBytes());
        assertThat(store.read("key1")).isEqualTo("v2".getBytes());
    }

    @Test
    void read_nonexistent_returns_null() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        assertThat(store.read("no-such-key")).isNull();
    }

    @Test
    void isSelfReplicating_returns_true() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        assertThat(store.isSelfReplicating()).isTrue();
    }

    @Test
    void write_creates_git_commit() throws Exception {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.write("deploy.yaml", "content: true".getBytes());
        try (Git git = Git.open(tempDir.toFile())) {
            var commits = new ArrayList<RevCommit>();
            git.log().call().forEach(commits::add);
            assertThat(commits).hasSizeGreaterThanOrEqualTo(1);
            assertThat(commits.get(0).getFullMessage()).contains("deploy.yaml");
        }
    }

    @Test
    void did_encoded_in_commit_author_email() throws Exception {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.write("policy.yaml", "version: 1".getBytes());
        try (Git git = Git.open(tempDir.toFile())) {
            RevCommit commit = git.log().call().iterator().next();
            assertThat(commit.getAuthorIdent().getEmailAddress())
                    .isEqualTo(identity.did() + "@qhorus-p2p");
        }
    }

    @Test
    void external_commit_detection() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        assertThat(store.isExternalCommit("jane@example.com")).isTrue();
        assertThat(store.isExternalCommit("did:key:abc@qhorus-p2p")).isFalse();
    }

    @Test
    void registerChangeListener_fires_on_write() {
        var store    = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        var received = new AtomicReference<String>();
        store.registerChangeListener((k, v) -> received.set(k));
        store.write("key1", "content".getBytes());
        assertThat(received.get()).isEqualTo("key1");
    }

    @Test
    void write_commits_to_peer_branch() throws Exception {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.write("key1", "content".getBytes());
        try (Git git = Git.open(tempDir.toFile())) {
            String branch = git.getRepository().getBranch();
            assertThat(branch).startsWith("peers/");
            assertThat(branch).endsWith("/main");
        }
    }

    @Test
    void two_identities_write_to_different_branches() throws Exception {
        var  identity2 = new Ed25519Identity().generate();
        Path dir1      = tempDir.resolve("repo1");
        Path dir2      = tempDir.resolve("repo2");

        var store1 = GitStore.localOnly(dir1, identity, CollectionSemantic.LAST_WRITE);
        var store2 = GitStore.localOnly(dir2, identity2, CollectionSemantic.LAST_WRITE);

        store1.write("key1", "from-peer1".getBytes());
        store2.write("key1", "from-peer2".getBytes());

        try (Git git1 = Git.open(dir1.toFile());
             Git git2 = Git.open(dir2.toFile())) {
            String branch1 = git1.getRepository().getBranch();
            String branch2 = git2.getRepository().getBranch();
            assertThat(branch1).isNotEqualTo(branch2);
            assertThat(branch1).startsWith("peers/");
            assertThat(branch2).startsWith("peers/");
        }
    }

    @Test
    void concurrent_writes_do_not_corrupt() throws Exception {
        var store       = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        int threadCount = 5;
        var latch       = new CountDownLatch(threadCount);
        var errors      = new CopyOnWriteArrayList<Throwable>();

        for (int i = 0; i < threadCount; i++) {
            int idx = i;
            Thread.ofVirtual().start(() -> {
                try {
                    store.write("key-" + idx, ("value-" + idx).getBytes());
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    latch.countDown();
                }
            });
        }
        assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        assertThat(errors).isEmpty();
        for (int i = 0; i < threadCount; i++) {
            assertThat(store.read("key-" + i)).isEqualTo(("value-" + i).getBytes());
        }
    }

    @Test
    void push_failure_fires_onPushFailed() throws Exception {
        var store      = GitStore.repo(tempDir, "file:///nonexistent/remote", identity, CollectionSemantic.LAST_WRITE);
        var failedKeys = new CopyOnWriteArrayList<String>();
        store.registerCollectionListener(new io.casehub.qhorus.p2p.api.collection.CollectionListener<>() {
            @Override
            public void onChanged(String key, byte[] value, io.casehub.qhorus.p2p.api.collection.ChangeOrigin origin) {}

            @Override
            public void onPushFailed(String key, Exception cause) {
                failedKeys.add(key);
            }
        });
        store.write("deploy.yaml", "content".getBytes());
        Thread.sleep(1000);
        assertThat(failedKeys).contains("deploy.yaml");
    }

    @Test
    void write_on_A_fetched_by_B() throws Exception {
        Path bareDir = tempDir.resolve("bare");
        Git.init().setDirectory(bareDir.toFile()).setBare(true).call();
        String bareUrl = bareDir.toUri().toString();

        Path dirA      = tempDir.resolve("repoA");
        Path dirB      = tempDir.resolve("repoB");
        var  identityB = new Ed25519Identity().generate();

        var storeA = GitStore.repo(dirA, bareUrl, identity, CollectionSemantic.LAST_WRITE);
        var storeB = GitStore.repo(dirB, bareUrl, identityB, CollectionSemantic.LAST_WRITE);
        try {
            storeA.write("policy.yaml", "version: 1".getBytes());
            Thread.sleep(3000);

            storeB.triggerSync();
            Thread.sleep(500);

            assertThat(storeB.read("policy.yaml")).isEqualTo("version: 1".getBytes());
        } finally {
            storeA.close();
            storeB.close();
        }
    }

    @Test
    void fetch_fires_change_listener() throws Exception {
        Path bareDir = tempDir.resolve("bare");
        Git.init().setDirectory(bareDir.toFile()).setBare(true).call();
        String bareUrl = bareDir.toUri().toString();

        Path dirA      = tempDir.resolve("repoA");
        Path dirB      = tempDir.resolve("repoB");
        var  identityB = new Ed25519Identity().generate();

        var storeA = GitStore.repo(dirA, bareUrl, identity, CollectionSemantic.LAST_WRITE);
        var storeB = GitStore.repo(dirB, bareUrl, identityB, CollectionSemantic.LAST_WRITE);
        try {
            var changedKeys = new CopyOnWriteArrayList<String>();
            storeB.registerChangeListener((k, v) -> changedKeys.add(k));

            storeA.write("config.yaml", "v1".getBytes());
            Thread.sleep(3000);

            storeB.triggerSync();
            Thread.sleep(500);

            assertThat(changedKeys).contains("config.yaml");
        } finally {
            storeA.close();
            storeB.close();
        }
    }

    @Test
    void close_stops_executor_and_is_idempotent() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.startFetching(1);
        store.close();
        store.close();
    }

    @Test
    void startFetching_is_idempotent() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.startFetching(1);
        store.startFetching(1);
        store.close();
    }

    @Test
    void last_write_higher_hlc_wins() throws Exception {
        Path bareDir = tempDir.resolve("bare");
        Git.init().setDirectory(bareDir.toFile()).setBare(true).call();
        String bareUrl = bareDir.toUri().toString();

        Path dirA      = tempDir.resolve("repoA");
        Path dirB      = tempDir.resolve("repoB");
        var  identityB = new Ed25519Identity().generate();

        var storeA = GitStore.repo(dirA, bareUrl, identity, CollectionSemantic.LAST_WRITE);
        var storeB = GitStore.repo(dirB, bareUrl, identityB, CollectionSemantic.LAST_WRITE);
        try {
            storeA.write("config.yaml", "from-A".getBytes());
            Thread.sleep(50);
            storeB.write("config.yaml", "from-B".getBytes());
            Thread.sleep(3000);

            storeA.triggerSync();
            Thread.sleep(500);

            assertThat(storeA.read("config.yaml")).isEqualTo("from-B".getBytes());
        } finally {
            storeA.close();
            storeB.close();
        }
    }

    @Test
    void read_quarantined_key_throws_conflict_exception() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        store.write("key1", "content".getBytes());
        store.quarantineForTest("key1");
        assertThatThrownBy(() -> store.read("key1"))
                .isInstanceOf(CollectionConflictException.class);
    }

    @Test
    void onConflict_fires_for_quarantined_key() {
        var store          = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        var conflictedKeys = new CopyOnWriteArrayList<String>();
        store.registerCollectionListener(new CollectionListener<String, byte[]>() {
            @Override
            public void onChanged(String key, byte[] value, ChangeOrigin origin) {}

            @Override
            public void onConflict(String key) {
                conflictedKeys.add(key);
            }
        });
        store.write("key1", "content".getBytes());
        store.quarantineForTest("key1");
        assertThat(conflictedKeys).contains("key1");
    }

    @Test
    void append_reconciliation_unions_peer_branches() throws Exception {
        Path bareDir = tempDir.resolve("bare");
        Git.init().setDirectory(bareDir.toFile()).setBare(true).call();
        String bareUrl = bareDir.toUri().toString();

        Path dirA      = tempDir.resolve("repoA");
        Path dirB      = tempDir.resolve("repoB");
        var  identityB = new Ed25519Identity().generate();

        var storeA = GitStore.repo(dirA, bareUrl, identity, CollectionSemantic.APPEND);
        var storeB = GitStore.repo(dirB, bareUrl, identityB, CollectionSemantic.APPEND);
        try {
            storeA.write("entries.dat", "entry-A".getBytes());
            Thread.sleep(3000);
            storeB.write("entries.dat", "entry-B".getBytes());
            Thread.sleep(3000);

            storeA.triggerSync();
            Thread.sleep(500);

            byte[] result = storeA.read("entries.dat");
            assertThat(result).isNotNull();
            io.casehub.qhorus.p2p.core.crdt.GSet<String> gset =
                    io.casehub.qhorus.p2p.core.collection.CrdtSidecarSerializer.deserializeGSet(result);
            assertThat(gset.elements()).containsExactlyInAnyOrder("entry-A", "entry-B");
        } finally {
            storeA.close();
            storeB.close();
        }
    }

    @Test
    void collect_reconciliation_unions_peer_branches() throws Exception {
        Path bareDir = tempDir.resolve("bare");
        Git.init().setDirectory(bareDir.toFile()).setBare(true).call();
        String bareUrl = bareDir.toUri().toString();

        Path dirA      = tempDir.resolve("repoA");
        Path dirB      = tempDir.resolve("repoB");
        var  identityB = new Ed25519Identity().generate();

        var storeA = GitStore.repo(dirA, bareUrl, identity, CollectionSemantic.COLLECT);
        var storeB = GitStore.repo(dirB, bareUrl, identityB, CollectionSemantic.COLLECT);
        try {
            storeA.write("members.dat", "alice".getBytes());
            Thread.sleep(3000);
            storeB.write("members.dat", "bob".getBytes());
            Thread.sleep(3000);

            storeA.triggerSync();
            Thread.sleep(500);

            byte[] result = storeA.read("members.dat");
            assertThat(result).isNotNull();
            io.casehub.qhorus.p2p.core.crdt.OrSet<String> orset =
                    io.casehub.qhorus.p2p.core.collection.CrdtSidecarSerializer.deserializeOrSet(result);
            assertThat(orset.lookup()).containsExactlyInAnyOrder("alice", "bob");
        } finally {
            storeA.close();
            storeB.close();
        }
    }

    @Test
    void append_delete_has_no_effect() {
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.APPEND);
        store.write("entries.dat", "entry-A".getBytes());
        store.write("entries.dat", "entry-B".getBytes());

        byte[] before = store.read("entries.dat");
        io.casehub.qhorus.p2p.core.crdt.GSet<String> gset =
                io.casehub.qhorus.p2p.core.collection.CrdtSidecarSerializer.deserializeGSet(before);
        assertThat(gset.elements()).containsExactlyInAnyOrder("entry-A", "entry-B");

        store.remove("entries.dat");
        assertThat(store.read("entries.dat")).isNull();
    }

    @Test
    void convergence_fires_after_quiescence_window() throws Exception {
        var store         = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE, 1);
        var convergedKeys = new CopyOnWriteArrayList<String>();
        store.registerCollectionListener(new CollectionListener<String, byte[]>() {
            @Override
            public void onChanged(String key, byte[] value, ChangeOrigin origin) {}

            @Override
            public void onConverged(String key, byte[] lastKnownValue) {
                convergedKeys.add(key);
            }
        });
        store.write("key1", "content".getBytes());
        store.startFetching(1);
        Thread.sleep(3000);
        assertThat(convergedKeys).contains("key1");
        store.close();
    }

    @Test
    void convergence_does_not_fire_during_active_writes() throws Exception {
        var store         = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE, 2);
        var convergedKeys = new CopyOnWriteArrayList<String>();
        store.registerCollectionListener(new CollectionListener<String, byte[]>() {
            @Override
            public void onChanged(String key, byte[] value, ChangeOrigin origin) {}

            @Override
            public void onConverged(String key, byte[] lastKnownValue) {
                convergedKeys.add(key);
            }
        });
        store.write("key1", "v1".getBytes());
        store.startFetching(1);
        Thread.sleep(500);
        store.write("key1", "v2".getBytes());
        Thread.sleep(500);
        assertThat(convergedKeys).doesNotContain("key1");
        store.close();
    }


}

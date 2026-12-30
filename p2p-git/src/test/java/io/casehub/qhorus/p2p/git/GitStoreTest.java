package io.casehub.qhorus.p2p.git;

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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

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
        var store = GitStore.localOnly(tempDir, identity, CollectionSemantic.LAST_WRITE);
        var received = new AtomicReference<String>();
        store.registerChangeListener((k, v) -> received.set(k));
        store.write("key1", "content".getBytes());
        assertThat(received.get()).isEqualTo("key1");
    }
}

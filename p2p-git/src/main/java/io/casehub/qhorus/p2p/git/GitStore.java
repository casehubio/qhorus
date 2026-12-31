package io.casehub.qhorus.p2p.git;

import io.casehub.qhorus.p2p.api.collection.CollectionListener;
import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.collection.LocalStore;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.identity.Base58Btc;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Ref;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

public class GitStore implements LocalStore<String, byte[]> {

    private static final Logger LOG = Logger.getLogger(GitStore.class.getName());

    private final Path workingDir;
    private final Git git;
    private final PeerIdentity identity;
    private final CollectionSemantic semantic;
    private final String remoteUrl;
    private final List<BiConsumer<String, byte[]>> listeners = new CopyOnWriteArrayList<>();
    private final ReentrantLock                    gitLock   = new ReentrantLock();
    private final List<CollectionListener<String, byte[]>> collectionListeners = new CopyOnWriteArrayList<>();
    private final Set<String>                              pendingPushKeys     = ConcurrentHashMap.newKeySet();


    private GitStore(Path workingDir, Git git, PeerIdentity identity, CollectionSemantic semantic, String remoteUrl) {
        this.workingDir = workingDir;
        this.git = git;
        this.identity = identity;
        this.semantic = semantic;
        this.remoteUrl = remoteUrl;
    }

    public static GitStore repo(Path directory, String remoteUrl, PeerIdentity identity, CollectionSemantic semantic) {
        try {
            Git git;
            if (Files.exists(directory.resolve(".git"))) {
                git = Git.open(directory.toFile());
            } else {
                Files.createDirectories(directory);
                git = Git.init().setDirectory(directory.toFile()).call();
                git.commit()
                   .setAllowEmpty(true)
                   .setAuthor(identity.did(), identity.did() + "@qhorus-p2p")
                   .setMessage("init")
                   .call();
            }
            var    store      = new GitStore(directory, git, identity, semantic, remoteUrl);
            String peerBranch = store.peerBranchName();
            var    repo       = git.getRepository();
            Ref    existing   = repo.findRef(peerBranch);
            if (existing == null) {
                git.branchCreate().setName(peerBranch).call();
            }
            git.checkout().setName(peerBranch).call();
            return store;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (GitAPIException e) {
            throw new RuntimeException(e);
        }
    }

    public static GitStore localOnly(Path directory, PeerIdentity identity, CollectionSemantic semantic) {
        return repo(directory, null, identity, semantic);
    }

    @Override
    public void write(String key, byte[] value) {
        gitLock.lock();
        try {
            Path target = workingDir.resolve(key);
            Path temp   = Files.createTempFile(workingDir, key, ".tmp");
            Files.write(temp, value);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            git.add().addFilepattern(key).call();
            git.commit()
               .setAuthor(identity.did(), identity.did() + "@qhorus-p2p")
               .setMessage("put: " + key)
               .call();
            listeners.forEach(l -> l.accept(key, value));
            if (remoteUrl != null) {
                pendingPushKeys.add(key);
                asyncPush(Set.of(key));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (GitAPIException e) {
            throw new RuntimeException(e);
        } finally {
            gitLock.unlock();
        }
    }

    @Override
    public byte[] read(String key) {
        Path file = workingDir.resolve(key);
        if (!Files.exists(file)) return null;
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void remove(String key) {
        gitLock.lock();
        try {
            Path file = workingDir.resolve(key);
            if (Files.exists(file)) {
                git.rm().addFilepattern(key).call();
                git.commit()
                   .setAuthor(identity.did(), identity.did() + "@qhorus-p2p")
                   .setMessage("delete: " + key)
                   .call();
                listeners.forEach(l -> l.accept(key, null));
            }
        } catch (GitAPIException e) {
            throw new RuntimeException(e);
        } finally {
            gitLock.unlock();
        }
    }

    @Override
    public boolean isSelfReplicating() {
        return true;
    }

    @Override
    public void triggerSync() {if (remoteUrl != null) {asyncPush(Set.copyOf(pendingPushKeys));}}

    @Override
    public void registerChangeListener(BiConsumer<String, byte[]> listener) {
        listeners.add(listener);
    }

    public void registerCollectionListener(CollectionListener<String, byte[]> listener) {
        collectionListeners.add(listener);
    }


    public boolean isExternalCommit(String authorEmail) {
        return !authorEmail.endsWith("@qhorus-p2p");
    }

    public String extractDid(String authorEmail) {
        return authorEmail.replace("@qhorus-p2p", "");
    }

    String peerBranchName() {
        byte[] didBytes = identity.did().getBytes(StandardCharsets.UTF_8);
        return "peers/" + Base58Btc.encode(didBytes) + "/main";
    }


    private void asyncPush(Set<String> keys) {
        Thread.ofVirtual().start(() -> {
            try {
                git.push().setRemote(remoteUrl).call();
                pendingPushKeys.removeAll(keys);
            } catch (GitAPIException e) {
                LOG.log(Level.WARNING, "Push failed for remote " + remoteUrl, e);
                for (String key : keys) {
                    for (var listener : collectionListeners) {
                        try {
                            listener.onPushFailed(key, e);
                        } catch (Exception ex) {
                            LOG.log(Level.WARNING, "onPushFailed listener threw", ex);
                        }
                    }
                }
            }
        });
    }
}

package io.casehub.qhorus.p2p.git;

import io.casehub.qhorus.p2p.api.collection.CollectionConflictException;
import io.casehub.qhorus.p2p.api.collection.CollectionListener;
import io.casehub.qhorus.p2p.api.collection.CollectionSemantic;
import io.casehub.qhorus.p2p.api.collection.LocalStore;
import io.casehub.qhorus.p2p.api.identity.PeerIdentity;
import io.casehub.qhorus.p2p.core.clock.HybridLogicalClock;
import io.casehub.qhorus.p2p.core.collection.CrdtSidecarSerializer;
import io.casehub.qhorus.p2p.core.collection.StoreKeyValidator;
import io.casehub.qhorus.p2p.core.crdt.GSet;
import io.casehub.qhorus.p2p.core.crdt.OrSet;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

public class GitStore implements LocalStore<String, byte[]>, AutoCloseable {

    private static final Logger LOG = Logger.getLogger(GitStore.class.getName());

    private final    Path                                     workingDir;
    private final    Git                                      git;
    private final    PeerIdentity                             identity;
    private final    CollectionSemantic                       semantic;
    private final    String                                   remoteUrl;
    private final    int                                      convergenceWindowSeconds;
    private final    List<BiConsumer<String, byte[]>>         listeners           = new CopyOnWriteArrayList<>();
    private final    ReentrantLock                            gitLock             = new ReentrantLock();
    private final    List<CollectionListener<String, byte[]>> collectionListeners = new CopyOnWriteArrayList<>();
    private final    Set<String>                              pendingPushKeys     = ConcurrentHashMap.newKeySet();
    private final    Map<String, HybridLogicalClock>          localHlcMap         = new ConcurrentHashMap<>();
    private final    Set<String>                              conflictedKeys      = ConcurrentHashMap.newKeySet();
    private final    Map<String, java.time.Instant>           lastChangeTime      = new ConcurrentHashMap<>();
    private final    Set<String>                              convergedKeys       = ConcurrentHashMap.newKeySet();
    private volatile ScheduledExecutorService                 executor;
    private volatile boolean                                  closed              = false;
    private          HybridLogicalClock                       hlc                 = HybridLogicalClock.of(0, 0);

    private GitStore(Path workingDir, Git git, PeerIdentity identity, CollectionSemantic semantic,
                     String remoteUrl, int convergenceWindowSeconds) {
        this.workingDir               = workingDir;
        this.git                      = git;
        this.identity                 = identity;
        this.semantic                 = semantic;
        this.remoteUrl                = remoteUrl;
        this.convergenceWindowSeconds = convergenceWindowSeconds;
    }

    public static GitStore repo(Path directory, String remoteUrl, PeerIdentity identity, CollectionSemantic semantic) {
        return repo(directory, remoteUrl, identity, semantic, 5);
    }

    public static GitStore repo(Path directory, String remoteUrl, PeerIdentity identity,
                                CollectionSemantic semantic, int convergenceWindowSeconds) {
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
            if (remoteUrl != null) {
                var config = git.getRepository().getConfig();
                config.setString("remote", "origin", "url", remoteUrl);
                config.setString("remote", "origin", "fetch", "+refs/heads/*:refs/remotes/origin/*");
                config.save();
            }
            var    store      = new GitStore(directory, git, identity, semantic, remoteUrl, convergenceWindowSeconds);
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
        return repo(directory, null, identity, semantic, 5);
    }

    public static GitStore localOnly(Path directory, PeerIdentity identity, CollectionSemantic semantic,
                                     int convergenceWindowSeconds) {
        return repo(directory, null, identity, semantic, convergenceWindowSeconds);
    }

    public synchronized void startFetching(long intervalSeconds) {
        if (executor != null) {return;}
        executor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory());
        executor.scheduleAtFixedRate(this::fetchAndMerge, intervalSeconds, intervalSeconds,
                                     java.util.concurrent.TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        if (closed) {return;}
        closed = true;
        if (executor != null) {
            executor.shutdownNow();
        }
        git.close();
    }

    void fetchAndMerge() {
        if (closed) {return;}
        if (remoteUrl != null) {
            try {
                git.fetch().setRemote("origin").call();
            } catch (GitAPIException e) {
                LOG.log(Level.WARNING, "Fetch failed for remote " + remoteUrl, e);
            }

            gitLock.lock();
            try {
                var    repo         = git.getRepository();
                var    refs         = repo.getRefDatabase().getRefsByPrefix("refs/remotes/origin/");
                String myPeerBranch = peerBranchName();

                for (Ref ref : refs) {
                    String refName = ref.getName();
                    if (refName.endsWith(myPeerBranch)) {continue;}

                    if (semantic == CollectionSemantic.LAST_WRITE) {
                        mergeLastWrite(repo, ref);
                    } else if (semantic == CollectionSemantic.APPEND) {
                        mergeAppend(repo, ref);
                    } else if (semantic == CollectionSemantic.COLLECT) {
                        mergeCollect(repo, ref);
                    } else {
                        mergeDefault(repo, ref);
                    }
                }
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Merge failed", e);
            } finally {
                gitLock.unlock();
            }
        }
        checkConvergence();
    }

    private void mergeLastWrite(org.eclipse.jgit.lib.Repository repo, Ref remotePeerRef) throws IOException {
        try (var revWalk = new org.eclipse.jgit.revwalk.RevWalk(repo)) {
            var tipCommit = revWalk.parseCommit(remotePeerRef.getObjectId());

            try (var treeWalk = new org.eclipse.jgit.treewalk.TreeWalk(repo)) {
                treeWalk.addTree(tipCommit.getTree());
                treeWalk.setRecursive(true);
                while (treeWalk.next()) {
                    String path    = treeWalk.getPathString();
                    byte[] content = repo.open(treeWalk.getObjectId(0)).getBytes();

                    HybridLogicalClock remoteHlc = null;
                    String             remoteDid = null;
                    try {
                        for (var commit : git.log().add(remotePeerRef.getObjectId()).addPath(path).setMaxCount(1).call()) {
                            var parsed = parseHlcFromMessage(commit.getShortMessage());
                            if (parsed != null) {
                                remoteHlc = parsed.hlc();
                                remoteDid = extractDid(commit.getAuthorIdent().getEmailAddress());
                            }
                        }
                    } catch (GitAPIException e) {
                        LOG.log(Level.WARNING, "Failed to find commit for " + path, e);
                    }

                    HybridLogicalClock localHlc = localHlcMap.get(path);
                    boolean            remoteWins;

                    if (localHlc == null) {
                        remoteWins = true;
                    } else if (remoteHlc == null) {
                        byte[] existing = Files.exists(workingDir.resolve(path)) ? Files.readAllBytes(workingDir.resolve(path)) : null;
                        if (!java.util.Arrays.equals(content, existing)) {
                            quarantine(path);
                        }
                        continue;
                    } else {
                        int cmp = remoteHlc.compareTo(localHlc);
                        if (cmp > 0) {
                            remoteWins = true;
                        } else if (cmp == 0) {
                            remoteWins = remoteDid != null && remoteDid.compareTo(identity.did()) > 0;
                        } else {
                            remoteWins = false;
                        }
                    }

                    if (remoteWins) {
                        Path   localFile = workingDir.resolve(path);
                        byte[] existing  = Files.exists(localFile) ? Files.readAllBytes(localFile) : null;
                        if (!java.util.Arrays.equals(content, existing)) {
                            Files.createDirectories(localFile.getParent());
                            Files.write(localFile, content);
                            if (remoteHlc != null) {
                                localHlcMap.put(path, remoteHlc);
                                hlc = hlc.receive(remoteHlc, System.currentTimeMillis());
                            }
                            lastChangeTime.put(path, java.time.Instant.now());
                            convergedKeys.remove(path);
                            final byte[] c = content;
                            listeners.forEach(l -> l.accept(path, c));
                        }
                    }
                }
            }
        }
    }

    private void mergeAppend(org.eclipse.jgit.lib.Repository repo, Ref remotePeerRef) throws IOException {
        try (var revWalk = new org.eclipse.jgit.revwalk.RevWalk(repo)) {
            var tipCommit = revWalk.parseCommit(remotePeerRef.getObjectId());
            try (var treeWalk = new org.eclipse.jgit.treewalk.TreeWalk(repo)) {
                treeWalk.addTree(tipCommit.getTree());
                treeWalk.setRecursive(true);
                while (treeWalk.next()) {
                    String path        = treeWalk.getPathString();
                    byte[] remoteBytes = repo.open(treeWalk.getObjectId(0)).getBytes();

                    GSet<String> remoteGSet;
                    try {remoteGSet = CrdtSidecarSerializer.deserializeGSet(remoteBytes);} catch (Exception e) {
                        continue;
                    }

                    Path         localFile = workingDir.resolve(path);
                    GSet<String> localGSet = GSet.empty();
                    if (Files.exists(localFile)) {
                        try {
                            localGSet = CrdtSidecarSerializer.deserializeGSet(Files.readAllBytes(localFile));
                        } catch (Exception e) { /* start fresh */ }
                    }

                    GSet<String> merged = localGSet.merge(remoteGSet);
                    if (!merged.equals(localGSet)) {
                        byte[] mergedBytes = CrdtSidecarSerializer.serializeGSet(merged);
                        Files.createDirectories(localFile.getParent());
                        Files.write(localFile, mergedBytes);
                        lastChangeTime.put(path, java.time.Instant.now());
                        convergedKeys.remove(path);
                        final byte[] mb = mergedBytes;
                        listeners.forEach(l -> l.accept(path, mb));
                    }
                }
            }
        }
    }

    private void mergeCollect(org.eclipse.jgit.lib.Repository repo, Ref remotePeerRef) throws IOException {
        try (var revWalk = new org.eclipse.jgit.revwalk.RevWalk(repo)) {
            var tipCommit = revWalk.parseCommit(remotePeerRef.getObjectId());
            try (var treeWalk = new org.eclipse.jgit.treewalk.TreeWalk(repo)) {
                treeWalk.addTree(tipCommit.getTree());
                treeWalk.setRecursive(true);
                while (treeWalk.next()) {
                    String path        = treeWalk.getPathString();
                    byte[] remoteBytes = repo.open(treeWalk.getObjectId(0)).getBytes();

                    OrSet<String> remoteOrSet;
                    try {remoteOrSet = CrdtSidecarSerializer.deserializeOrSet(remoteBytes);} catch (Exception e) {
                        continue;
                    }

                    Path          localFile  = workingDir.resolve(path);
                    OrSet<String> localOrSet = OrSet.empty();
                    if (Files.exists(localFile)) {
                        try {
                            localOrSet = CrdtSidecarSerializer.deserializeOrSet(Files.readAllBytes(localFile));
                        } catch (Exception e) { /* start fresh */ }
                    }

                    OrSet<String> merged = localOrSet.merge(remoteOrSet);
                    if (!merged.equals(localOrSet)) {
                        byte[] mergedBytes = CrdtSidecarSerializer.serializeOrSet(merged);
                        Files.createDirectories(localFile.getParent());
                        Files.write(localFile, mergedBytes);
                        lastChangeTime.put(path, java.time.Instant.now());
                        convergedKeys.remove(path);
                        final byte[] mb = mergedBytes;
                        listeners.forEach(l -> l.accept(path, mb));
                    }
                }
            }
        }
    }

    private void mergeDefault(org.eclipse.jgit.lib.Repository repo, Ref ref) throws IOException {
        try (var revWalk = new org.eclipse.jgit.revwalk.RevWalk(repo);
             var treeWalk = new org.eclipse.jgit.treewalk.TreeWalk(repo)) {
            var commit = revWalk.parseCommit(ref.getObjectId());
            treeWalk.addTree(commit.getTree());
            treeWalk.setRecursive(true);
            while (treeWalk.next()) {
                String path      = treeWalk.getPathString();
                var    loader    = repo.open(treeWalk.getObjectId(0));
                byte[] content   = loader.getBytes();
                Path   localFile = workingDir.resolve(path);
                byte[] existing  = Files.exists(localFile) ? Files.readAllBytes(localFile) : null;
                if (!java.util.Arrays.equals(content, existing)) {
                    Files.createDirectories(localFile.getParent());
                    Files.write(localFile, content);
                    listeners.forEach(l -> l.accept(path, content));
                }
            }
        }
    }

    private void checkConvergence() {
        var now = java.time.Instant.now();
        var newlyConverged = new java.util.ArrayList<String>();
        lastChangeTime.forEach((key, lastChange) -> {
            if (!convergedKeys.contains(key)
                && java.time.Duration.between(lastChange, now).getSeconds() >= convergenceWindowSeconds) {
                newlyConverged.add(key);
            }
        });
        for (String key : newlyConverged) {
            convergedKeys.add(key);
            byte[] value = readInternal(key);
            for (var listener : collectionListeners) {
                try {listener.onConverged(key, value);} catch (Exception e) {
                    LOG.log(Level.WARNING, "onConverged threw", e);
                }
            }
        }
    }


    private void quarantine(String key) {
        conflictedKeys.add(key);
        for (var listener : collectionListeners) {
            try {
                listener.onConflict(key);
            } catch (Exception e) {
                LOG.log(Level.WARNING, "onConflict listener threw", e);
            }
        }
    }

    void quarantineForTest(String key) {
        quarantine(key);
    }

    private byte[] wrapForSemantic(String key, byte[] value) throws IOException {
        if (semantic == CollectionSemantic.APPEND) {
            Path         target  = workingDir.resolve(key);
            GSet<String> current = GSet.empty();
            if (Files.exists(target)) {
                try {current = CrdtSidecarSerializer.deserializeGSet(Files.readAllBytes(target));} catch (Exception e) {
                    current = GSet.empty();
                }
            }
            current = current.add(new String(value, StandardCharsets.UTF_8));
            return CrdtSidecarSerializer.serializeGSet(current);
        } else if (semantic == CollectionSemantic.COLLECT) {
            Path          target  = workingDir.resolve(key);
            OrSet<String> current = OrSet.empty();
            if (Files.exists(target)) {
                try {
                    current = CrdtSidecarSerializer.deserializeOrSet(Files.readAllBytes(target));
                } catch (Exception e) {current = OrSet.empty();}
            }
            current = current.add(new String(value, StandardCharsets.UTF_8));
            return CrdtSidecarSerializer.serializeOrSet(current);
        }
        return value;
    }


    private record ParsedHlc(HybridLogicalClock hlc) {}

    static ParsedHlc parseHlcFromMessage(String message) {
        if (!message.startsWith("put: ")) {return null;}
        int hlcIdx = message.lastIndexOf(" hlc=");
        if (hlcIdx < 0) {return null;}
        String   hlcStr = message.substring(hlcIdx + 5);
        String[] parts  = hlcStr.split(":");
        if (parts.length != 2) {return null;}
        try {
            long physicalMs     = Long.parseLong(parts[0]);
            int  logicalCounter = Integer.parseInt(parts[1]);
            return new ParsedHlc(HybridLogicalClock.of(physicalMs, logicalCounter));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public void write(String key, byte[] value) {
        StoreKeyValidator.validate(key, workingDir);
        gitLock.lock();
        try {
            hlc = hlc.send(System.currentTimeMillis());
            localHlcMap.put(key, hlc);
            conflictedKeys.remove(key);
            lastChangeTime.put(key, java.time.Instant.now());
            convergedKeys.remove(key);

            byte[] dataToWrite = wrapForSemantic(key, value);

            Path target = workingDir.resolve(key);
            Path temp   = Files.createTempFile(workingDir, key, ".tmp");
            Files.write(temp, dataToWrite);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            git.add().addFilepattern(key).call();
            git.commit()
               .setAuthor(identity.did(), identity.did() + "@qhorus-p2p")
               .setMessage("put: " + key + " hlc=" + hlc.physicalMs() + ":" + hlc.logicalCounter())
               .call();
            listeners.forEach(l -> l.accept(key, dataToWrite));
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
        StoreKeyValidator.validate(key, workingDir);
        if (conflictedKeys.contains(key)) {
            throw new CollectionConflictException(key);
        }
        Path file = workingDir.resolve(key);
        if (!Files.exists(file)) {return null;}
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    byte[] readInternal(String key) {
        StoreKeyValidator.validate(key, workingDir);
        Path file = workingDir.resolve(key);
        if (!Files.exists(file)) {return null;}
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void remove(String key) {
        StoreKeyValidator.validate(key, workingDir);
        gitLock.lock();
        try {
            Path file = workingDir.resolve(key);
            if (Files.exists(file)) {
                git.rm().addFilepattern(key).call();
                git.commit()
                   .setAuthor(identity.did(), identity.did() + "@qhorus-p2p")
                   .setMessage("delete: " + key)
                   .call();
                localHlcMap.remove(key);
                conflictedKeys.remove(key);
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
    public void triggerSync() {
        if (remoteUrl == null) {return;}
        if (executor != null) {
            executor.submit(this::fetchAndMerge);
        } else {
            fetchAndMerge();
        }
        asyncPush(Set.copyOf(pendingPushKeys));
    }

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
        String refSpec = "refs/heads/" + peerBranchName() + ":refs/heads/" + peerBranchName();
        Thread.ofVirtual().start(() -> {
            try {
                git.push().setRemote("origin")
                   .setRefSpecs(new org.eclipse.jgit.transport.RefSpec(refSpec))
                   .call();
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

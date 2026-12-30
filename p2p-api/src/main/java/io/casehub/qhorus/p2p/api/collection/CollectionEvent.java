package io.casehub.qhorus.p2p.api.collection;

public interface CollectionEvent {

    String collectionName();

    String key();

    byte[] value();

    ChangeType changeType();

    String agentDid();

    byte[] contentHash();

    byte[] signedPayload();

    byte[] signature();
}

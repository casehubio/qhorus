package io.casehub.qhorus.p2p.api.collection;

public class CollectionConflictException extends RuntimeException {

    private final String key;

    public CollectionConflictException(String key) {
        super("Unresolvable conflict for key: " + key);
        this.key = key;
    }

    public String key() {
        return key;
    }
}

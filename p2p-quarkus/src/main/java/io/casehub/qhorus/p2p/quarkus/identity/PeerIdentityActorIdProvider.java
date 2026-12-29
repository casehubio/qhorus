package io.casehub.qhorus.p2p.quarkus.identity;

import io.casehub.qhorus.api.spi.InstanceActorIdProvider;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

@ApplicationScoped
@Alternative
@Priority(1)
public class PeerIdentityActorIdProvider implements InstanceActorIdProvider {

    private static final String DID_KEY_PREFIX = "did:key:";
    private static final String P2P_PREFIX = "p2p:";

    private final Instance<P2PActorIdMapping> customMapping;

    @Inject
    public PeerIdentityActorIdProvider(Instance<P2PActorIdMapping> customMapping) {
        this.customMapping = customMapping;
    }

    @Override
    public String resolve(String instanceId) {
        if (instanceId == null || instanceId.isEmpty()) {
            return instanceId;
        }

        if (instanceId.startsWith(DID_KEY_PREFIX)) {
            if (customMapping.isResolvable()) {
                var mapped = customMapping.get().mapDid(instanceId);
                if (mapped.isPresent()) {
                    return mapped.get();
                }
            }
            return P2P_PREFIX + instanceId.substring(DID_KEY_PREFIX.length());
        }

        return instanceId;
    }
}

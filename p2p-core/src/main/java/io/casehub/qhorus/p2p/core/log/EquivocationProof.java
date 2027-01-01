package io.casehub.qhorus.p2p.core.log;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.core.merkle.MerkleHash;

import java.security.PublicKey;

public record EquivocationProof(
        String equivocatingDid,
        MerkleHash forkPoint,
        EventLogEntry existingEntry,
        EventLogEntry conflictingEntry,
        String detectorDid
) {
    public boolean verify(PeerIdentityProvider identityProvider) {
        if (!existingEntry.previousHash().equals(conflictingEntry.previousHash())) {
            return false;
        }
        if (existingEntry.hash().equals(conflictingEntry.hash())) {
            return false;
        }
        if (!existingEntry.agentDid().equals(conflictingEntry.agentDid())) {
            return false;
        }
        if (!equivocatingDid.equals(existingEntry.agentDid())) {
            return false;
        }
        PublicKey pk = identityProvider.resolvePublicKey(equivocatingDid);
        return existingEntry.verify(pk) && conflictingEntry.verify(pk);
    }
}

package io.casehub.qhorus.p2p.trust.federation;

import io.casehub.qhorus.p2p.trust.InteractionGraph;
import io.casehub.qhorus.p2p.trust.TrustState;
import io.casehub.qhorus.p2p.trust.TrustTier;
import io.casehub.qhorus.p2p.trust.TrustTierConfig;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public class FederationGraphBuilder {

    private static final Logger LOG = Logger.getLogger(FederationGraphBuilder.class.getName());

    public void buildFederationEdges(InteractionGraph graph,
                                     FederationState federationState,
                                     TrustState trustState,
                                     TrustTierConfig tierConfig,
                                     Map<String, Double> networkTrust) {
        List<String> t4Anchors = findT4Anchors(networkTrust, tierConfig);

        // Pass 1: clear ALL stale federation edges before computing W
        for (var entry : federationState.allFederations().entrySet()) {
            var    record       = entry.getValue();
            String syntheticDid = record.syntheticDid();
            graph.clearEdgesFrom(syntheticDid);
            for (String t4Did : t4Anchors) {
                graph.removeEdge(t4Did, syntheticDid);
            }
        }

        // Snapshot W per T4 anchor from clean local-only graph
        boolean allZeroW = t4Anchors.stream()
                .allMatch(did -> graph.totalOutgoingWeight(did) < 1e-9);
        var anchorWeights = new HashMap<String, Double>();
        if (allZeroW && !t4Anchors.isEmpty()) {
            LOG.warning("All T4 anchors have W=0, using fallback W=1.0");
        }
        for (String t4Did : t4Anchors) {
            double W = allZeroW ? 1.0 : graph.totalOutgoingWeight(t4Did);
            anchorWeights.put(t4Did, W);
        }

        // Pass 2: add fresh edges using snapshotted W
        for (var entry : federationState.allFederations().entrySet()) {
            var record = entry.getValue();
            if (record.status() != FederationStatus.ACTIVE) {continue;}
            if (record.latestCredential() == null || record.latestCredential().isExpired()) {continue;}

            String syntheticDid = record.syntheticDid();

            for (String t4Did : t4Anchors) {
                double W = anchorWeights.get(t4Did);
                if (W > 0) {
                    graph.addInteraction(t4Did, syntheticDid, record.discountFactor() * W);
                }
            }

            for (var scoreEntry : record.latestCredential().scores().entrySet()) {
                graph.addInteraction(syntheticDid, scoreEntry.getKey(), scoreEntry.getValue());
            }
        }
    }

    private List<String> findT4Anchors(Map<String, Double> networkTrust,
                                        TrustTierConfig tierConfig) {
        var anchors = new ArrayList<String>();
        for (var entry : networkTrust.entrySet()) {
            TrustTier tier = TrustTier.fromScore(entry.getValue(), 1, tierConfig);
            if (tier == TrustTier.T4) {
                anchors.add(entry.getKey());
            }
        }
        return anchors;
    }
}

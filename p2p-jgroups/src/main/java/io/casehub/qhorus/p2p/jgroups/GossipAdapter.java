package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;
import io.casehub.qhorus.p2p.core.transport.GossipEnvelope;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class GossipAdapter {

    private final Map<String, EventLog> channelLogs;
    private final JGroupsTransport transport;
    private final PeerIdentityProvider identityProvider;

    public GossipAdapter(Map<String, EventLog> channelLogs, JGroupsTransport transport, PeerIdentityProvider identityProvider) {
        this.channelLogs = channelLogs;
        this.transport = transport;
        this.identityProvider = identityProvider;
    }

    public void gossipEntry(String channelId, EventLogEntry entry) {
        GossipEnvelope envelope = new GossipEnvelope(channelId, entry);
        transport.broadcast(new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), entry.agentDid()));
    }

    public void handleIncoming(TransportMessage message) {
        if (!"GOSSIP_ENVELOPE".equals(message.type())) { return; }
        try {
            GossipEnvelope envelope = GossipEnvelope.deserialize(message.payload());
            EventLog log = channelLogs.get(envelope.channelId());
            if (log != null) {
                log.append(envelope.entry());
            }
        } catch (Exception e) {
            // rejected — invalid envelope, bad signature, broken chain, or un-joined channel
        }
    }
}

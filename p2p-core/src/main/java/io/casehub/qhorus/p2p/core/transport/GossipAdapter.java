package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;

import java.util.Map;

public class GossipAdapter {

    private final Map<String, EventLog> channelLogs;
    private final TransportProvider transport;
    private final PeerIdentityProvider identityProvider;

    public GossipAdapter(Map<String, EventLog> channelLogs, TransportProvider transport,
                         PeerIdentityProvider identityProvider) {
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

package io.casehub.qhorus.p2p.core.transport;

import io.casehub.qhorus.p2p.api.identity.PeerIdentityProvider;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import io.casehub.qhorus.p2p.core.log.AppendResult;
import io.casehub.qhorus.p2p.core.log.EquivocationProof;
import io.casehub.qhorus.p2p.core.log.EventLog;
import io.casehub.qhorus.p2p.core.log.EventLogEntry;

import java.util.Map;
import java.util.function.Consumer;

public class GossipAdapter {

    private final Map<String, EventLog> channelLogs;
    private final TransportProvider transport;
    private final PeerIdentityProvider identityProvider;
    private Consumer<EquivocationProof> equivocationHandler;

    public GossipAdapter(Map<String, EventLog> channelLogs, TransportProvider transport,
                         PeerIdentityProvider identityProvider) {
        this.channelLogs = channelLogs;
        this.transport = transport;
        this.identityProvider = identityProvider;
    }

    public void setEquivocationHandler(Consumer<EquivocationProof> handler) {
        this.equivocationHandler = handler;
    }

    public void gossipEntry(String channelId, EventLogEntry entry) {
        GossipEnvelope envelope = new GossipEnvelope(channelId, entry);
        transport.broadcast(new TransportMessage("GOSSIP_ENVELOPE", envelope.serialize(), entry.agentDid()));
    }

    public void handleIncoming(TransportMessage message) {
        if (!"GOSSIP_ENVELOPE".equals(message.type())) {return;}
        try {
            GossipEnvelope envelope = GossipEnvelope.deserialize(message.payload());
            EventLog       log      = channelLogs.get(envelope.channelId());
            if (log != null) {
                AppendResult result = log.append(envelope.entry());
                if (result.status() == AppendResult.Status.EQUIVOCATION_DETECTED
                    && equivocationHandler != null) {
                    equivocationHandler.accept(result.equivocationProof());
                }
            }
        } catch (Exception e) {
            // deserialization failure — not an EventLog concern
        }
    }
}

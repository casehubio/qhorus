package io.casehub.qhorus.p2p.jgroups;

import io.casehub.qhorus.p2p.api.transport.PeerInfo;
import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.casehub.qhorus.p2p.api.transport.TransportProvider;
import org.jgroups.Address;
import org.jgroups.JChannel;
import org.jgroups.Message;
import org.jgroups.Receiver;
import org.jgroups.View;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.function.Consumer;

public class JGroupsTransport implements TransportProvider, Receiver {

    private final String                                              configResource;
    private       JChannel                                            channel;
    private       Consumer<TransportMessage>                          messageHandler;
    private       String                                              localDid;
    private final java.util.concurrent.ConcurrentMap<Address, String> addressToDid = new java.util.concurrent.ConcurrentHashMap<>();

    public JGroupsTransport(String configResource) {
        this.configResource = configResource;
    }

    public static JGroupsTransport defaults() {
        return new JGroupsTransport("jgroups-p2p-udp.xml");
    }

    public static JGroupsTransport tcp() {
        return new JGroupsTransport("jgroups-p2p-tcp.xml");
    }

    @Override
    public void start(PeerInfo localPeer, Consumer<TransportMessage> messageHandler) {
        this.messageHandler = messageHandler;
        this.localDid       = localPeer.did();
        try {
            channel = new JChannel(configResource);
            channel.setReceiver(this);
            channel.setName(localPeer.did());
            channel.connect("qhorus-p2p");
            addressToDid.put(channel.getAddress(), localDid);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to start JGroups channel", e);
        }
    }

    @Override
    public void send(PeerInfo target, TransportMessage message) {
        try {
            Address dest = findAddress(target.did());
            if (dest != null) {
                channel.send(dest, serialize(message));
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to send message", e);
        }
    }

    @Override
    public void broadcast(TransportMessage message) {
        try {
            channel.send(null, serialize(message));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to broadcast message", e);
        }
    }

    @Override
    public void stop() {
        if (channel != null) {
            channel.close();
        }
    }

    @Override
    public void receive(Message msg) {
        if (messageHandler == null) {return;}
        try {
            TransportMessage transportMessage = deserialize(msg.getArray());
            if ("_DID_ANNOUNCE".equals(transportMessage.type())) {
                addressToDid.put(msg.getSrc(), transportMessage.senderDid());
                return;
            }
            messageHandler.accept(transportMessage);
        } catch (Exception e) {
            // ignore malformed messages
        }
    }

    @Override
    public void viewAccepted(View newView) {
        if (channel != null && localDid != null) {
            try {
                channel.send(null, serialize(
                        new TransportMessage("_DID_ANNOUNCE", new byte[0], localDid)));
            } catch (Exception e) {
                // best effort DID announcement
            }
        }
    }

    public JChannel jChannel() {
        return channel;
    }

    public java.util.Map<Address, String> addressMap() {
        return java.util.Collections.unmodifiableMap(addressToDid);
    }

    private Address findAddress(String did) {
        if (channel == null) {return null;}
        for (var entry : addressToDid.entrySet()) {
            if (did.equals(entry.getValue())) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static byte[] serialize(TransportMessage msg) throws IOException {
        try (var bos = new ByteArrayOutputStream(); var oos = new ObjectOutputStream(bos)) {
            oos.writeUTF(msg.type());
            oos.writeInt(msg.payload().length);
            oos.write(msg.payload());
            oos.writeUTF(msg.senderDid());
            oos.flush();
            return bos.toByteArray();
        }
    }

    private static TransportMessage deserialize(byte[] data) throws IOException {
        try (var bis = new ByteArrayInputStream(data); var ois = new ObjectInputStream(bis)) {
            String type      = ois.readUTF();
            int    len       = ois.readInt();
            byte[] payload   = ois.readNBytes(len);
            String senderDid = ois.readUTF();
            return new TransportMessage(type, payload, senderDid);
        }
    }
}

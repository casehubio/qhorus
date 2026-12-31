package io.casehub.qhorus.p2p.libp2p;

import io.casehub.qhorus.p2p.api.transport.TransportMessage;
import io.libp2p.core.Stream;
import io.libp2p.core.multistream.StrictProtocolBinding;
import io.libp2p.protocol.ProtocolHandler;
import io.libp2p.protocol.ProtocolMessageHandler;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

class DirectMessageProtocol extends io.libp2p.protocol.ProtocolHandler<DirectMessageProtocol.Controller> {

    private static final Logger LOG         = Logger.getLogger(DirectMessageProtocol.class.getName());
    static final         String PROTOCOL_ID = "/qhorus/direct/1.0.0";

    private final Consumer<TransportMessage> messageHandler;

    DirectMessageProtocol(Consumer<TransportMessage> messageHandler) {
        super(1048576L, 30000L);
        this.messageHandler = messageHandler;
    }

    @Override
    protected CompletableFuture<Controller> onStartInitiator(io.libp2p.core.Stream stream) {
        var controller = new Controller(stream);
        return CompletableFuture.completedFuture(controller);
    }

    @Override
    protected CompletableFuture<Controller> onStartResponder(io.libp2p.core.Stream stream) {
        stream.pushHandler(new ProtocolMessageHandler<ByteBuf>() {
            @Override
            public void onMessage(io.libp2p.core.Stream stream, ByteBuf msg) {
                byte[] raw = new byte[msg.readableBytes()];
                msg.readBytes(raw);
                byte[] data = stripVarintPrefix(raw);
                try {
                    TransportMessage transportMsg = Libp2pTransport.deserialize(data);
                    if (messageHandler != null) {
                        messageHandler.accept(transportMsg);
                    }
                } catch (IOException e) {
                    LOG.log(Level.WARNING, "Failed to deserialize direct message", e);
                }
            }
        });
        return CompletableFuture.completedFuture(new Controller(stream));
    }

    DirectMessageBinding toBinding() {
        return new DirectMessageBinding(this);
    }

    private static byte[] stripVarintPrefix(byte[] data) {
        if (data.length < 2) {return data;}
        if ((data[0] & 0xFF) == 0xAC && (data[1] & 0xFF) == 0xED) {return data;}
        int offset = 0;
        while (offset < data.length && (data[offset] & 0x80) != 0) {
            offset++;
        }
        offset++;
        if (offset >= data.length) {return data;}
        return java.util.Arrays.copyOfRange(data, offset, data.length);
    }


    static class DirectMessageBinding extends StrictProtocolBinding<Controller> {
        DirectMessageBinding(DirectMessageProtocol protocol) {
            super(PROTOCOL_ID, protocol);
        }
    }

    static class Controller {
        private final io.libp2p.core.Stream stream;

        Controller(io.libp2p.core.Stream stream) {
            this.stream = stream;
        }

        void sendMessage(byte[] data) {
            stream.writeAndFlush(Unpooled.wrappedBuffer(data));
        }

        void close() {
            stream.closeWrite();
        }
    }
}

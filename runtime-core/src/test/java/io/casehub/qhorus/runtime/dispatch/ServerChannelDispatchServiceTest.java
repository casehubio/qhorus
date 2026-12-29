package io.casehub.qhorus.runtime.dispatch;

import io.casehub.qhorus.api.dispatch.ChannelEvent;
import io.casehub.qhorus.api.message.DispatchResult;
import io.casehub.qhorus.api.message.MessageDispatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.runtime.message.MessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ServerChannelDispatchServiceTest {

    private MessageService messageService;
    private ServerChannelDispatchService service;

    @BeforeEach
    void setUp() {
        messageService = mock(MessageService.class);
        service = new ServerChannelDispatchService(messageService);
    }

    @Test
    void dispatch_delegates_to_message_service_with_all_fields() {
        UUID channelId = UUID.randomUUID();
        when(messageService.dispatch(any())).thenReturn(
                new DispatchResult(1L, channelId, "agent-a", MessageType.COMMAND,
                        "corr-1", null, null, "agent-b", null, null, null, 0, null, null));

        service.dispatch(channelId, MessageType.COMMAND, "review PR",
                "agent-a", "agent-b", "corr-1", Map.of("key", "val"));

        ArgumentCaptor<MessageDispatch> captor = ArgumentCaptor.forClass(MessageDispatch.class);
        verify(messageService).dispatch(captor.capture());

        MessageDispatch dispatched = captor.getValue();
        assertEquals(channelId, dispatched.channelId());
        assertEquals(MessageType.COMMAND, dispatched.type());
        assertEquals("review PR", dispatched.content());
        assertEquals("agent-a", dispatched.sender());
        assertEquals("agent-b", dispatched.target());
        assertEquals("corr-1", dispatched.correlationId());
    }

    @Test
    void subscribe_registers_listener() {
        UUID channelId = UUID.randomUUID();
        AtomicReference<ChannelEvent> received = new AtomicReference<>();
        Consumer<ChannelEvent> listener = received::set;

        service.subscribe(channelId, listener);
        assertTrue(service.hasSubscribers(channelId));
    }

    @Test
    void unsubscribe_removes_listener() {
        UUID channelId = UUID.randomUUID();
        Consumer<ChannelEvent> listener = e -> {};

        service.subscribe(channelId, listener);
        service.unsubscribe(channelId, listener);
        assertFalse(service.hasSubscribers(channelId));
    }
}

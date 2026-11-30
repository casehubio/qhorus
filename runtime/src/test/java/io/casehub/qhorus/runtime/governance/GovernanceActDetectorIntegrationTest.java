package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.identity.ActorType;
import io.casehub.qhorus.api.channel.ChannelCreateRequest;
import io.casehub.qhorus.api.message.MessageDispatch;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.runtime.channel.ChannelService;
import io.casehub.qhorus.runtime.ledger.MessageLedgerEntryRepository;
import io.casehub.qhorus.runtime.message.MessageService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class GovernanceActDetectorIntegrationTest {

    @Inject ChannelService channelService;
    @Inject MessageService messageService;
    @Inject MessageLedgerEntryRepository ledgerRepo;

    @Test
    void dispatchedCommand_assignmentPattern_recordsTemplateMatch() {
        String channelName = "test-gov-match-" + UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() ->
                channelService.create(ChannelCreateRequest.builder(channelName).build()));

        var result = QuarkusTransaction.requiringNew().call(() ->
                messageService.dispatch(MessageDispatch.builder()
                        .channelId(channel.id())
                        .sender("agent-tester")
                        .type(MessageType.COMMAND)
                        .content("assigning security-audit to agent-alpha")
                        .actorType(ActorType.AGENT)
                        .build()));

        QuarkusTransaction.requiringNew().run(() -> {
            var entry = ledgerRepo.findByMessageId(result.messageId());
            assertTrue(entry.isPresent(), "Ledger entry must exist");
            var e = entry.get();
            assertEquals("governance:task", e.templateNamespace);
            assertEquals("assignment", e.templateName);
            assertNotNull(e.templateFields);
            assertNotNull(e.templateScore);
        });
    }

    @Test
    void dispatchedStatus_arbitraryContent_noTemplateMatch() {
        String channelName = "test-gov-nomatch-" + UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() ->
                channelService.create(ChannelCreateRequest.builder(channelName).build()));

        var result = QuarkusTransaction.requiringNew().call(() ->
                messageService.dispatch(MessageDispatch.builder()
                        .channelId(channel.id())
                        .sender("agent-tester")
                        .type(MessageType.STATUS)
                        .content("processing step 3 of 5")
                        .actorType(ActorType.AGENT)
                        .build()));

        QuarkusTransaction.requiringNew().run(() -> {
            var entry = ledgerRepo.findByMessageId(result.messageId());
            assertTrue(entry.isPresent(), "Ledger entry must exist");
            var e = entry.get();
            assertNull(e.templateNamespace);
        });
    }

    @Test
    void implicitCommitment_recordsTemplateMatch() {
        String channelName = "test-gap-" + UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() ->
                channelService.create(ChannelCreateRequest.builder(channelName).build()));

        var result = QuarkusTransaction.requiringNew().call(() ->
                messageService.dispatch(MessageDispatch.builder()
                        .channelId(channel.id())
                        .sender("agent-tester")
                        .type(MessageType.STATUS)
                        .content("I'll handle the deployment")
                        .actorType(ActorType.AGENT)
                        .build()));

        QuarkusTransaction.requiringNew().run(() -> {
            var entry = ledgerRepo.findByMessageId(result.messageId());
            assertTrue(entry.isPresent(), "Ledger entry must exist");
            var e = entry.get();
            assertEquals("governance:implicit", e.templateNamespace);
            assertEquals("implicit_commitment", e.templateName);
        });
    }
}

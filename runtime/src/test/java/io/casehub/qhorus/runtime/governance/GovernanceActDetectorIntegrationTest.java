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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class GovernanceActDetectorIntegrationTest {

    @Inject ChannelService channelService;
    @Inject MessageService messageService;
    @Inject MessageLedgerEntryRepository ledgerRepo;
    @Inject
            io.casehub.qhorus.runtime.governance.StructuredDeclarationHolder structuredDeclarationHolder;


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
    void dispatchedStatus_arbitraryContent_producesUnmatchedSentinel() {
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
            assertEquals("governance:unmatched", e.templateNamespace);
            assertEquals("unmatched", e.templateName);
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

    @Test
    void dispatchWithStructuredDeclaration_populatesLedgerWithScore1() {
        String channelName = "test-structured-" + java.util.UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() -> {
            var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
            return channelService.setPolicyOverrides(ch.id(),
                                                     java.util.Map.of("governance-layers", "MCP_STRUCTURED"));
        });

        var result = QuarkusTransaction.requiringNew().call(() -> {
            structuredDeclarationHolder.set(
                    new io.casehub.qhorus.api.governance.StructuredDeclaration(
                            "governance:task", "assignment",
                            java.util.Map.of("task", "bug-123", "assignee", "agent-alpha")));
            try {
                return messageService.dispatch(MessageDispatch.builder()
                                                              .channelId(channel.id())
                                                              .sender("agent-tester")
                                                              .type(MessageType.COMMAND)
                                                              .content("assigning bug-123 to agent-alpha")
                                                              .actorType(io.casehub.platform.api.identity.ActorType.AGENT)
                                                              .build());
            } finally {
                structuredDeclarationHolder.clear();
            }
        });

        QuarkusTransaction.requiringNew().run(() -> {
            var entry = ledgerRepo.findByMessageId(result.messageId());
            assertTrue(entry.isPresent());
            var e = entry.get();
            assertEquals("governance:task", e.templateNamespace);
            assertEquals("assignment", e.templateName);
            assertEquals(1.0, e.templateScore, 0.001);
        });
    }

    @Test
    void dispatchWithMismatch_producesWarningAdvisory() {
        String channelName = "test-mismatch-" + java.util.UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() -> {
            var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
            return channelService.setPolicyOverrides(ch.id(),
                                                     java.util.Map.of("governance-layers", "MCP_STRUCTURED"));
        });

        var result = QuarkusTransaction.requiringNew().call(() -> {
            structuredDeclarationHolder.set(
                    new io.casehub.qhorus.api.governance.StructuredDeclaration(
                            "governance:review", "review_request", java.util.Map.of()));
            try {
                return messageService.dispatch(MessageDispatch.builder()
                                                              .channelId(channel.id())
                                                              .sender("agent-tester")
                                                              .type(MessageType.COMMAND)
                                                              .content("assigning security-audit to agent-alpha")
                                                              .actorType(io.casehub.platform.api.identity.ActorType.AGENT)
                                                              .build());
            } finally {
                structuredDeclarationHolder.clear();
            }
        });

        org.assertj.core.api.Assertions.assertThat(result.advisories()).anyMatch(a ->
                                                                                         "governance:mismatch".equals(a.source()));
    }

    @Test
    void dispatchWithoutLayer_ignoresStructured() {
        String channelName = "test-nolayer-" + java.util.UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() ->
                                                                     channelService.create(ChannelCreateRequest.builder(channelName).build()));

        var result = QuarkusTransaction.requiringNew().call(() -> {
            structuredDeclarationHolder.set(
                    new io.casehub.qhorus.api.governance.StructuredDeclaration(
                            "governance:task", "assignment", java.util.Map.of()));
            try {
                return messageService.dispatch(MessageDispatch.builder()
                                                              .channelId(channel.id())
                                                              .sender("agent-tester")
                                                              .type(MessageType.COMMAND)
                                                              .content("assigning bug-123 to agent-alpha")
                                                              .actorType(io.casehub.platform.api.identity.ActorType.AGENT)
                                                              .build());
            } finally {
                structuredDeclarationHolder.clear();
            }
        });

        org.assertj.core.api.Assertions.assertThat(result.advisories().stream()
                                                         .filter(a -> "governance:structured".equals(a.source()))
                                                         .findFirst()).isEmpty();
    }

    @Test
    void dispatchWithCorpusMatch_upgradesScore() {
        String channelName = "test-corpus-" + UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() -> {
            var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
            return channelService.setPolicyOverrides(ch.id(),
                                                     java.util.Map.of("governance-layers", "CORPUS_MATCH"));
        });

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
            assertTrue(entry.isPresent());
            var e = entry.get();
            assertEquals("governance:task", e.templateNamespace);
            assertEquals("assignment", e.templateName);
            assertEquals(1.0, e.templateScore, 0.001);
        });
    }

    @Test
    void dispatchWithCorpusMatchAndStructured_bothPresent() {
        String channelName = "test-both-" + UUID.randomUUID().toString().substring(0, 8);

        var channel = QuarkusTransaction.requiringNew().call(() -> {
            var ch = channelService.create(ChannelCreateRequest.builder(channelName).build());
            return channelService.setPolicyOverrides(ch.id(),
                                                     java.util.Map.of("governance-layers", "MCP_STRUCTURED,CORPUS_MATCH"));
        });

        var result = QuarkusTransaction.requiringNew().call(() -> {
            structuredDeclarationHolder.set(
                    new io.casehub.qhorus.api.governance.StructuredDeclaration(
                            "governance:task", "assignment",
                            java.util.Map.of("task", "bug-123", "assignee", "agent-alpha")));
            try {
                return messageService.dispatch(MessageDispatch.builder()
                                                              .channelId(channel.id())
                                                              .sender("agent-tester")
                                                              .type(MessageType.COMMAND)
                                                              .content("assigning bug-123 to agent-alpha")
                                                              .actorType(ActorType.AGENT)
                                                              .build());
            } finally {
                structuredDeclarationHolder.clear();
            }
        });

        QuarkusTransaction.requiringNew().run(() -> {
            var entry = ledgerRepo.findByMessageId(result.messageId());
            assertTrue(entry.isPresent());
            var e = entry.get();
            assertEquals("governance:task", e.templateNamespace);
            assertEquals("assignment", e.templateName);
            assertEquals(1.0, e.templateScore, 0.001);
        });

        org.assertj.core.api.Assertions.assertThat(result.advisories().stream().map(a -> a.source()).toList())
                                       .contains("governance:structured", "governance:corpus");
    }

    @Test
    void dispatchWithoutCorpusMatch_detectSource() {
        String channelName = "test-baseline-" + UUID.randomUUID().toString().substring(0, 8);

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

        org.assertj.core.api.Assertions.assertThat(result.advisories().stream()
                                                         .filter(a -> "governance:corpus".equals(a.source()))
                                                         .findFirst()).isEmpty();

        org.assertj.core.api.Assertions.assertThat(result.advisories().stream()
                                                         .filter(a -> "governance:detect".equals(a.source()))
                                                         .findFirst()).isPresent();
    }
}

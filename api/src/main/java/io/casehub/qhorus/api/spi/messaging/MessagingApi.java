package io.casehub.qhorus.api.spi.messaging;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.message.CancelWaitResult;
import io.casehub.qhorus.api.message.DeleteMessageResult;
import io.casehub.qhorus.api.message.DispatchMessageRequest;
import io.casehub.qhorus.api.message.DispatchResult;
import io.casehub.qhorus.api.message.ErasureResult;
import io.casehub.qhorus.api.message.Message;
import io.casehub.qhorus.api.message.MessageReactions;
import io.casehub.qhorus.api.message.Reaction;
import io.casehub.qhorus.api.message.ReactionGroup;
import io.casehub.qhorus.api.message.WaitResult;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@McpDomain(value = "qhorus/messaging", app = "qhorus", summary = "Message dispatch, replies, reactions, search")
public interface MessagingApi {

    @GeneratePlugin(name = "qhorus.message", description = "Get a message by ID", subject = "id")
    @PlatformQuery("Get a message by ID")
    Message message(Long id);

    @GeneratePlugin(name = "qhorus.replies", description = "Get replies to a message", subject = "messageId")
    @PlatformQuery("Get replies to a message")
    List<Message> replies(Long messageId, Optional<Long> afterId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.search-messages", description = "Search messages across channels or within a specific channel", subject = "query")
    @PlatformQuery("Search messages across channels or within a specific channel")
    List<Message> searchMessages(String query, Optional<UUID> channelId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.reactions", description = "Get reactions for a message", exclude = true)
    @PlatformQuery("Get reactions for a message")
    List<ReactionGroup> reactions(Long messageId);

    @GeneratePlugin(name = "qhorus.reactions-batch", description = "Get reactions for multiple messages", exclude = true)
    @PlatformQuery("Get reactions for multiple messages")
    List<MessageReactions> reactionsBatch(List<Long> messageIds);

    @GeneratePlugin(name = "qhorus.dispatch-message", description = "Dispatch a message to a channel", subject = "input")
    @PlatformMutation("Dispatch a message")
    DispatchResult dispatchMessage(DispatchMessageRequest input);

    @GeneratePlugin(name = "qhorus.delete-message", description = "Delete a message", subject = "messageId")
    @PlatformMutation("Delete a message")
    DeleteMessageResult deleteMessage(Long messageId);

    @GeneratePlugin(name = "qhorus.react", description = "Add a reaction to a message", subject = "messageId")
    @PlatformMutation("Add a reaction")
    Reaction react(Long messageId, String emoji);

    @GeneratePlugin(name = "qhorus.unreact", description = "Remove a reaction from a message", subject = "messageId")
    @PlatformMutation("Remove a reaction")
    boolean unreact(Long messageId, String emoji);

    @GeneratePlugin(name = "qhorus.respond-to-approval", description = "Respond to an approval request", subject = "correlationId")
    @PlatformMutation("Respond to an approval request")
    DispatchResult respondToApproval(String correlationId, String responseText, UUID channelId);

    @GeneratePlugin(name = "qhorus.cancel-wait", description = "Cancel a pending wait for reply", subject = "correlationId")
    @PlatformMutation("Cancel a wait")
    CancelWaitResult cancelWait(String correlationId);

    @GeneratePlugin(name = "qhorus.wait-for-reply", description = "Wait for a reply in a channel", subject = "channelId")
    @PlatformMutation("Wait for a reply in a channel")
    WaitResult waitForReply(UUID channelId, String correlationId, Optional<Integer> timeoutSeconds);

    @GeneratePlugin(name = "qhorus.request-approval", description = "Request approval in a channel", subject = "channelId")
    @PlatformMutation("Request approval in a channel")
    WaitResult requestApproval(UUID channelId, String content, Optional<Integer> timeoutSeconds);

    @GeneratePlugin(name = "qhorus.correct-message", description = "Correct a message — replaces the content", subject = "channelId")
    @PlatformMutation("Correct a message — replaces the content of an existing message")
    DispatchResult correctMessage(UUID channelId, Long messageId, String correctedContent);

    @GeneratePlugin(name = "qhorus.retract-message", description = "Retract a message — marks it as withdrawn", subject = "channelId")
    @PlatformMutation("Retract a message — marks it as withdrawn")
    DispatchResult retractMessage(UUID channelId, Long messageId, String reason);

    @GeneratePlugin(name = "qhorus.erase-message-content", description = "Erase message content — GDPR/retention tombstone", subject = "ledgerEntryId")
    @PlatformMutation("Erase message content — GDPR/retention tombstone")
    ErasureResult eraseMessageContent(UUID ledgerEntryId, String reason);
}

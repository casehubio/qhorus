package io.casehub.qhorus.api.spi.channels;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.channel.BackendInfo;
import io.casehub.qhorus.api.channel.CapacityThresholdConfig;
import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.channel.ChannelCreateRequest;
import io.casehub.qhorus.api.channel.ChannelEnforcementConfig;
import io.casehub.qhorus.api.channel.ChannelMembership;
import io.casehub.qhorus.api.channel.ChannelPage;
import io.casehub.qhorus.api.channel.ParticipationPolicyMode;
import io.casehub.qhorus.api.channel.ChannelProtocolConfig;
import io.casehub.qhorus.api.channel.ChannelQuery;
import io.casehub.qhorus.api.channel.ChannelRoutingConfig;
import io.casehub.qhorus.api.channel.ChannelSummaryResult;
import io.casehub.qhorus.api.channel.ClearChannelResult;
import io.casehub.qhorus.api.channel.DeleteSpaceResult;
import io.casehub.qhorus.api.channel.ForceReleaseResult;
import io.casehub.qhorus.api.channel.MessageDeliveryStatus;
import io.casehub.qhorus.api.channel.RoutingDiagnostic;
import io.casehub.qhorus.api.channel.Space;
import io.casehub.qhorus.api.channel.SpaceCreateRequest;
import io.casehub.qhorus.api.channel.TopicMergeResult;
import io.casehub.qhorus.api.channel.TypeConstraintsRequest;
import io.casehub.qhorus.api.channel.TopicMoveResult;
import io.casehub.qhorus.api.channel.TopicRenameResult;
import io.casehub.qhorus.api.channel.UnreadCount;
import io.casehub.qhorus.api.message.Message;
import io.casehub.qhorus.api.message.Topic;
import io.casehub.qhorus.api.message.TopicSummary;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@McpDomain(value = "qhorus/channels", app = "qhorus", summary = "Channel lifecycle — create, query, join, leave, archive")
public interface ChannelsApi {

    // --- Channel queries ---

    @GeneratePlugin(name = "qhorus.channels",
                    description = "List channels matching filter criteria")
    @PlatformQuery("List channels matching filter criteria")
    ChannelPage channels(ChannelQuery query);

    @GeneratePlugin(name = "qhorus.channel",
                    description = "Get a channel by ID or name",
                    subject = "id")
    @PlatformQuery("Get a channel by ID or name")
    Channel channel(UUID id, String name);

    @GeneratePlugin(name = "qhorus.channel-messages",
                    description = "Get messages in a channel",
                    subject = "channelId")
    @PlatformQuery("Get messages in a channel")
    List<Message> channelMessages(UUID channelId, Optional<Long> afterId, Optional<Integer> limit);

    // --- Channel mutations ---

    @GeneratePlugin(name = "qhorus.create-channel",
                    description = "Create a new channel")
    @PlatformMutation("Create a new channel")
    Channel createChannel(ChannelCreateRequest input);

    @GeneratePlugin(name = "qhorus.delete-channel",
                    description = "Delete a channel",
                    subject = "channelId")
    @PlatformMutation("Delete a channel")
    long deleteChannel(UUID channelId, Boolean force);

    @GeneratePlugin(name = "qhorus.pause-channel",
                    description = "Pause a channel",
                    subject = "channelId")
    @PlatformMutation("Pause a channel")
    Channel pauseChannel(UUID channelId);

    @GeneratePlugin(name = "qhorus.resume-channel",
                    description = "Resume a paused channel",
                    subject = "channelId")
    @PlatformMutation("Resume a paused channel")
    Channel resumeChannel(UUID channelId);

    @GeneratePlugin(name = "qhorus.clear-channel",
                    description = "Clear all non-event messages from a channel",
                    subject = "channelId")
    @PlatformMutation("Clear all non-event messages from a channel")
    ClearChannelResult clearChannel(UUID channelId);

    // --- Channel config mutations ---

    @GeneratePlugin(name = "qhorus.set-channel-rate-limits",
                    description = "Update channel rate limits",
                    subject = "channelId")
    @PlatformMutation("Update channel rate limits")
    Channel setChannelRateLimits(UUID channelId, Integer perChannel, Integer perInstance);

    @GeneratePlugin(name = "qhorus.set-delivery-tracking",
                    description = "Set delivery tracking on a channel",
                    subject = "channelId")
    @PlatformMutation("Set delivery tracking on a channel")
    Channel setDeliveryTracking(UUID channelId, Boolean tracking);

    @GeneratePlugin(name = "qhorus.set-channel-writers",
                    description = "Set channel write ACL",
                    subject = "channelId")
    @PlatformMutation("Set channel write ACL")
    Channel setChannelWriters(UUID channelId, List<String> allowedWriters);

    @GeneratePlugin(name = "qhorus.set-channel-admins",
                    description = "Set channel admin instances",
                    subject = "channelId")
    @PlatformMutation("Set channel admin instances")
    Channel setChannelAdmins(UUID channelId, List<String> adminInstances);

    @GeneratePlugin(name = "qhorus.set-channel-reviewers",
                    description = "Set channel reviewer instances",
                    subject = "channelId")
    @PlatformMutation("Set channel reviewer instances")
    Channel setChannelReviewers(UUID channelId, List<String> reviewerInstances);

    @GeneratePlugin(name = "qhorus.set-channel-type-constraints",
                    description = "Set channel message type constraints",
                    subject = "channelId")
    @PlatformMutation("Set channel message type constraints")
    Channel setChannelTypeConstraints(UUID channelId, TypeConstraintsRequest constraints);

    // --- Protocol ---

    @GeneratePlugin(name = "qhorus.protocols", exclude = true)
    @PlatformQuery("List all registered channel protocol names")
    List<String> protocols();

    @GeneratePlugin(name = "qhorus.channel-protocols", exclude = true)
    @PlatformQuery("Get protocol configuration for a channel")
    ChannelProtocolConfig channelProtocols(UUID channelId);

    @GeneratePlugin(name = "qhorus.set-channel-protocols",
                    description = "Set channel protocols",
                    subject = "channelId")
    @PlatformMutation("Set channel protocols")
    Channel setChannelProtocols(UUID channelId, List<String> protocols);

    @GeneratePlugin(name = "qhorus.set-protocol-participants",
                    description = "Set protocol participants for a channel",
                    subject = "channelId")
    @PlatformMutation("Set protocol participants for a channel")
    Channel setProtocolParticipants(UUID channelId, List<String> participants);

    // --- Enforcement ---

    @GeneratePlugin(name = "qhorus.channel-enforcement", exclude = true)
    @PlatformQuery("Get enforcement configuration for a channel")
    ChannelEnforcementConfig channelEnforcement(UUID channelId);

    @GeneratePlugin(name = "qhorus.set-enforcement-mode",
                    description = "Set enforcement mode on a channel",
                    subject = "channelId")
    @PlatformMutation("Set enforcement mode on a channel — mode: ADVISORY, BLOCKING, QUARANTINE")
    Channel setEnforcementMode(UUID channelId, String mode);

    @GeneratePlugin(name = "qhorus.set-enforcement-exclusions",
                    description = "Set enforcement exclusions for a channel",
                    subject = "channelId")
    @PlatformMutation("Set enforcement exclusions for a channel")
    Channel setEnforcementExclusions(UUID channelId, List<String> exclusions);

    // --- Mesh Participation ---

    @GeneratePlugin(name = "qhorus.channel-participation-policy", exclude = true)
    @PlatformQuery("Get participation policy for a channel")
    ParticipationPolicyMode channelParticipationPolicy(UUID channelId);

    @GeneratePlugin(name = "qhorus.set-participation-policy",
                    description = "Set participation policy on a channel",
                    subject = "channelId")
    @PlatformMutation("Set participation policy on a channel (OPEN, AUTO_REGISTER, ENFORCE)")
    Channel setParticipationPolicy(UUID channelId, String policy);

    // --- Policy Overrides ---

    @GeneratePlugin(name = "qhorus.channel-policy-overrides", exclude = true)
    @PlatformQuery("Get policy overrides for a channel")
    java.util.Map<String, String> channelPolicyOverrides(UUID channelId);

    @GeneratePlugin(name = "qhorus.set-policy-overrides",
                    description = "Set or merge policy overrides on a channel",
                    subject = "channelId")
    @PlatformMutation("Set or merge policy overrides on a channel — null values remove keys")
    Channel setPolicyOverrides(UUID channelId, String overridesJson);

    // --- Routing ---

    @GeneratePlugin(name = "qhorus.routing-config", exclude = true)
    @PlatformQuery("Get routing configuration for a channel")
    ChannelRoutingConfig routingConfig(UUID channelId);

    @GeneratePlugin(name = "qhorus.routing-candidates", exclude = true)
    @PlatformQuery("Diagnostic: show routing candidates for a capability")
    RoutingDiagnostic routingCandidates(String capability, UUID channelId);

    @GeneratePlugin(name = "qhorus.set-routing-config",
                    description = "Set routing trust threshold for a channel",
                    subject = "channelId")
    @PlatformMutation("Set routing trust threshold for a channel")
    Channel setRoutingConfig(UUID channelId, Double trustThreshold);

    // --- Summary ---

    @GeneratePlugin(name = "qhorus.channel-summary",
                    description = "Get maintained summary for a channel",
                    subject = "channelId")
    @PlatformQuery("Get maintained summary for a channel")
    ChannelSummaryResult channelSummary(UUID channelId);

    @GeneratePlugin(name = "qhorus.update-channel-summary",
                    description = "Set or update a channel's summary text",
                    subject = "channelId")
    @PlatformMutation("Set or update a channel's summary text")
    ChannelSummaryResult updateChannelSummary(UUID channelId, String summary);

    @GeneratePlugin(name = "qhorus.configure-channel-summary",
                    description = "Configure auto-update thresholds for channel summary",
                    subject = "channelId")
    @PlatformMutation("Configure auto-update thresholds for channel summary")
    ChannelSummaryResult configureChannelSummary(UUID channelId, Integer updateAfterMessages, Integer updateAfterSeconds);

    @GeneratePlugin(name = "qhorus.trigger-channel-summary-update",
                    description = "Trigger an immediate summary update via the configured hook",
                    subject = "channelId")
    @PlatformMutation("Trigger an immediate summary update via the configured hook")
    ChannelSummaryResult triggerChannelSummaryUpdate(UUID channelId);

    // --- Projection ---

    @GeneratePlugin(name = "qhorus.projections", exclude = true)
    @PlatformQuery("List all registered projection names")
    List<String> projections();

    @GeneratePlugin(name = "qhorus.project-channel",
                    description = "Project a channel's message history through a named projection",
                    subject = "channelId")
    @PlatformQuery("Project a channel's message history through a named projection")
    String projectChannel(UUID channelId, String projectionName, Optional<Integer> maxMessages, Optional<String> topic);

    // --- Capacity thresholds ---

    @GeneratePlugin(name = "qhorus.redistribution-threshold", exclude = true)
    @PlatformQuery("Get per-channel redistribution capacity threshold")
    CapacityThresholdConfig redistributionThreshold(UUID channelId);

    @GeneratePlugin(name = "qhorus.routing-capacity-threshold", exclude = true)
    @PlatformQuery("Get per-channel routing capacity threshold")
    CapacityThresholdConfig routingCapacityThreshold(UUID channelId);

    @GeneratePlugin(name = "qhorus.set-redistribution-threshold",
                    description = "Set per-channel redistribution capacity threshold",
                    subject = "channelId")
    @PlatformMutation("Set per-channel redistribution capacity threshold")
    Channel setRedistributionThreshold(UUID channelId, Double threshold);

    @GeneratePlugin(name = "qhorus.set-routing-capacity-threshold",
                    description = "Set per-channel routing capacity threshold",
                    subject = "channelId")
    @PlatformMutation("Set per-channel routing capacity threshold")
    Channel setRoutingCapacityThreshold(UUID channelId, Double threshold);

    // --- Topic queries ---

    @GeneratePlugin(name = "qhorus.topics",
                    description = "List all topics in a channel with message counts and activity timestamps",
                    subject = "channelId")
    @PlatformQuery("List all topics in a channel with message counts and activity timestamps")
    List<TopicSummary> topics(UUID channelId);

    // --- Topic mutations ---

    @GeneratePlugin(name = "qhorus.resolve-topic",
                    description = "Mark a topic as resolved",
                    subject = "channelId")
    @PlatformMutation("Mark a topic as resolved")
    Topic resolveTopic(UUID channelId, String topicName, String actorId);

    @GeneratePlugin(name = "qhorus.unresolve-topic",
                    description = "Unresolve a previously resolved topic",
                    subject = "channelId")
    @PlatformMutation("Unresolve a previously resolved topic")
    Topic unresolveTopic(UUID channelId, String topicName);

    @GeneratePlugin(name = "qhorus.rename-topic",
                    description = "Rename a topic and update all messages",
                    subject = "channelId")
    @PlatformMutation("Rename a topic and update all messages")
    TopicRenameResult renameTopic(UUID channelId, String oldName, String newName, String actorId);

    @GeneratePlugin(name = "qhorus.merge-topics",
                    description = "Merge a source topic into a target topic",
                    subject = "channelId")
    @PlatformMutation("Merge a source topic into a target topic")
    TopicMergeResult mergeTopics(UUID channelId, String sourceTopic, String targetTopic, String actorId);

    @GeneratePlugin(name = "qhorus.move-topic",
                    description = "Move all messages in a topic from one channel to another")
    @PlatformMutation("Move all messages in a topic from one channel to another")
    TopicMoveResult moveTopic(UUID sourceChannelId, String topicName, UUID targetChannelId, String actorId);

    // --- Membership queries ---

    @GeneratePlugin(name = "qhorus.members",
                    description = "List all members of a channel with their roles",
                    subject = "channelId")
    @PlatformQuery("List all members of a channel with their roles")
    List<ChannelMembership> members(UUID channelId);

    @GeneratePlugin(name = "qhorus.unread-counts",
                    description = "Get unread message counts across all channels for a member")
    @PlatformQuery("Get unread message counts across all channels for a member")
    List<UnreadCount> unreadCounts(String memberId);

    @GeneratePlugin(name = "qhorus.message-delivery-status", exclude = true)
    @PlatformQuery("Check which channel members have received a specific message")
    List<MessageDeliveryStatus> messageDeliveryStatus(UUID channelId, Long messageId);

    // --- Membership mutations ---

    @GeneratePlugin(name = "qhorus.join-channel",
                    description = "Join a channel as a member with a specified role",
                    subject = "channelId")
    @PlatformMutation("Join a channel as a member with a specified role")
    ChannelMembership joinChannel(UUID channelId, String memberId, String role);

    @GeneratePlugin(name = "qhorus.leave-channel",
                    description = "Leave a channel, removing membership",
                    subject = "channelId")
    @PlatformMutation("Leave a channel, removing membership")
    ChannelMembership leaveChannel(UUID channelId, String memberId);

    @GeneratePlugin(name = "qhorus.mark-channel-read",
                    description = "Mark a channel as read up to a specific message ID",
                    subject = "channelId")
    @PlatformMutation("Mark a channel as read up to a specific message ID")
    UnreadCount markChannelRead(UUID channelId, String memberId, Long messageId);

    // --- Space queries ---

    @GeneratePlugin(name = "qhorus.space",
                    description = "Get a space by ID",
                    subject = "id")
    @PlatformQuery("Get a space by ID")
    Space space(UUID id);

    @GeneratePlugin(name = "qhorus.spaces",
                    description = "List spaces, optionally filtered by parent")
    @PlatformQuery("List spaces, optionally filtered by parent")
    List<Space> spaces(UUID parentSpaceId);

    @GeneratePlugin(name = "qhorus.space-channels",
                    description = "List all channels belonging to a space",
                    subject = "spaceId")
    @PlatformQuery("List all channels belonging to a space")
    List<Channel> spaceChannels(UUID spaceId);

    // --- Space mutations ---

    @GeneratePlugin(name = "qhorus.create-space",
                    description = "Create an organizational space to group related channels")
    @PlatformMutation("Create an organizational space to group related channels")
    Space createSpace(SpaceCreateRequest request);

    @GeneratePlugin(name = "qhorus.delete-space",
                    description = "Delete a space",
                    subject = "spaceId")
    @PlatformMutation("Delete a space")
    DeleteSpaceResult deleteSpace(UUID spaceId);

    @GeneratePlugin(name = "qhorus.rename-space",
                    description = "Rename a space",
                    subject = "spaceId")
    @PlatformMutation("Rename a space")
    Space renameSpace(UUID spaceId, String newName);

    @GeneratePlugin(name = "qhorus.update-space-description",
                    description = "Update a space's description",
                    subject = "spaceId")
    @PlatformMutation("Update a space's description")
    Space updateSpaceDescription(UUID spaceId, String description);

    @GeneratePlugin(name = "qhorus.move-space",
                    description = "Move a space to a new parent",
                    subject = "spaceId")
    @PlatformMutation("Move a space to a new parent")
    Space moveSpace(UUID spaceId, UUID newParentSpaceId);

    @GeneratePlugin(name = "qhorus.move-channel-to-space",
                    description = "Move a channel into a space",
                    subject = "channelId")
    @PlatformMutation("Move a channel into a space")
    Channel moveChannelToSpace(UUID channelId, UUID spaceId);

    // --- Gateway queries ---

    @GeneratePlugin(name = "qhorus.backends", exclude = true)
    @PlatformQuery("List registered channel backends for a channel")
    List<BackendInfo> backends(UUID channelId);

    // --- Gateway mutations ---

    @GeneratePlugin(name = "qhorus.register-backend",
                    description = "Register a channel backend",
                    subject = "channelId")
    @PlatformMutation("Register a channel backend")
    BackendInfo registerBackend(UUID channelId, String backendId, String backendType);

    @GeneratePlugin(name = "qhorus.deregister-backend",
                    description = "Remove a registered backend from a channel",
                    subject = "channelId")
    @PlatformMutation("Remove a registered backend from a channel")
    BackendInfo deregisterBackend(UUID channelId, String backendId);

    // --- Force release ---

    @GeneratePlugin(name = "qhorus.force-release-channel",
                    description = "Force-release a BARRIER or COLLECT channel",
                    subject = "channelId")
    @PlatformMutation("Force-release a BARRIER or COLLECT channel")
    ForceReleaseResult forceReleaseChannel(UUID channelId, String reason, String callerInstanceId);
}

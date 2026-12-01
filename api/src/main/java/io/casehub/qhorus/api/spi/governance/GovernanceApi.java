package io.casehub.qhorus.api.spi.governance;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.governance.GovernanceCorpusStats;
import io.casehub.qhorus.api.governance.GovernanceLedgerMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchResult;
import io.casehub.qhorus.api.governance.GovernanceNamespaceInfo;
import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.CommitmentPage;
import io.casehub.qhorus.api.message.CommitmentQuery;
import io.casehub.qhorus.api.watchdog.Watchdog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@McpDomain(value = "qhorus/governance", app = "qhorus", summary = "Channel governance — policies, voting, dispute resolution")
public interface GovernanceApi {

    @GeneratePlugin(name = "qhorus.commitments",
                    description = "List commitments matching filter criteria")
    @PlatformQuery("List commitments matching filter criteria")
    CommitmentPage commitments(CommitmentQuery query);

    @GeneratePlugin(name = "qhorus.pending-commitments",
                    description = "List non-terminal commitments across all channels")
    @PlatformQuery("List non-terminal commitments across all channels")
    List<Commitment> pendingCommitments();

    @GeneratePlugin(name = "qhorus.my-commitments",
                    description = "List commitments involving a specific agent on a channel",
                    subject = "channelId")
    @PlatformQuery("List commitments involving a specific agent on a channel")
    List<Commitment> myCommitments(UUID channelId, String sender, String role);

    @GeneratePlugin(name = "qhorus.commitment",
                    description = "Get commitment by correlationId",
                    subject = "correlationId")
    @PlatformQuery("Get commitment by correlationId")
    Commitment commitment(String correlationId);

    @GeneratePlugin(name = "qhorus.watchdogs",
                    description = "List all registered watchdog conditions")
    @PlatformQuery("List all registered watchdog conditions")
    List<Watchdog> watchdogs();

    @GeneratePlugin(name = "qhorus.register-watchdog",
                    description = "Register a watchdog condition for a channel",
                    subject = "conditionType")
    @PlatformMutation("Register a watchdog condition. conditionType: LOOP_DETECTED, OBLIGATION_FAN_OUT, CONVERSATION_STALL, ECHO_CHAMBER, DELIVERY_LAG, CIRCULAR_DELEGATION, CONTEXT_PRESSURE, BARRIER_STUCK. action: ALERT, PAUSE_CHANNEL, DEREGISTER_AGENT, QUARANTINE")
    Watchdog registerWatchdog(String conditionType, Optional<String> targetName,
            Optional<Integer> thresholdSeconds, Optional<Integer> thresholdCount,
            Optional<Integer> similarityPct, Optional<String> notificationChannel,
            String createdBy, Optional<String> action);

    @GeneratePlugin(name = "qhorus.delete-watchdog",
                    description = "Delete a watchdog by ID",
                    subject = "watchdogId")
    @PlatformMutation("Delete a watchdog by ID")
    boolean deleteWatchdog(UUID watchdogId);

    @GeneratePlugin(name = "qhorus.governance-namespaces",
                    description = "List all registered governance corpus namespaces with template counts")
    @PlatformQuery("List all registered governance corpus namespaces with template counts")
    List<GovernanceNamespaceInfo> governanceNamespaces();

    @GeneratePlugin(name = "qhorus.match-governance-act",
                    description = "Test a phrase against the governance corpus and return match result",
                    subject = "content")
    @PlatformQuery("Test a phrase against the governance corpus and return match result. messageType is optional — one of QUERY, COMMAND, RESPONSE, STATUS, DECLINE, HANDOFF, DONE, FAILURE, PROPOSE, EVENT")
    GovernanceMatchResult matchGovernanceAct(String content, Optional<String> messageType);

    @GeneratePlugin(name = "qhorus.governance-matches",
                    description = "Query ledger entries with governance act matches for a channel",
                    subject = "channelId")
    @PlatformQuery("Query ledger entries with governance act matches for a channel")
    List<GovernanceLedgerMatch> governanceMatches(UUID channelId, Optional<Long> afterSequence, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.governance-corpus-stats", exclude = true)
    @PlatformQuery("Get governance corpus statistics — namespace, template, and pattern counts")
    GovernanceCorpusStats governanceCorpusStats();


    @GeneratePlugin(name = "qhorus.set-governance-layers",
                    description = "Set governance extraction layers for a channel",
                    subject = "channelId")
    @PlatformMutation("Set governance extraction layers for a channel. Layers: MCP_STRUCTURED. Comma-separated.")
    java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> setGovernanceLayers(java.util.UUID channelId, String layers);

    @GeneratePlugin(name = "qhorus.get-governance-layers", exclude = true)
    @PlatformQuery("Get governance extraction layers configured for a channel")
    java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> getGovernanceLayers(java.util.UUID channelId);
}

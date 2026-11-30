package io.casehub.qhorus.api.spi.governance;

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

    @PlatformQuery("List commitments matching filter criteria")
    CommitmentPage commitments(CommitmentQuery query);

    @PlatformQuery("List non-terminal commitments across all channels")
    List<Commitment> pendingCommitments();

    @PlatformQuery("List commitments involving a specific agent on a channel")
    List<Commitment> myCommitments(UUID channelId, String sender, String role);

    @PlatformQuery("Get commitment by correlationId")
    Commitment commitment(String correlationId);

    @PlatformQuery("List all registered watchdog conditions")
    List<Watchdog> watchdogs();

    @PlatformMutation("Register a watchdog condition. conditionType: LOOP_DETECTED, OBLIGATION_FAN_OUT, CONVERSATION_STALL, ECHO_CHAMBER, DELIVERY_LAG, CIRCULAR_DELEGATION, CONTEXT_PRESSURE, BARRIER_STUCK. action: ALERT, PAUSE_CHANNEL, DEREGISTER_AGENT, QUARANTINE")
    Watchdog registerWatchdog(String conditionType, Optional<String> targetName,
            Optional<Integer> thresholdSeconds, Optional<Integer> thresholdCount,
            Optional<Integer> similarityPct, Optional<String> notificationChannel,
            String createdBy, Optional<String> action);

    @PlatformMutation("Delete a watchdog by ID")
    boolean deleteWatchdog(UUID watchdogId);

    @PlatformQuery("List all registered governance corpus namespaces with template counts")
    List<GovernanceNamespaceInfo> governanceNamespaces();

    @PlatformQuery("Test a phrase against the governance corpus and return match result. messageType is optional — one of QUERY, COMMAND, RESPONSE, STATUS, DECLINE, HANDOFF, DONE, FAILURE, PROPOSE, EVENT")
    GovernanceMatchResult matchGovernanceAct(String content, Optional<String> messageType);

    @PlatformQuery("Query ledger entries with governance act matches for a channel")
    List<GovernanceLedgerMatch> governanceMatches(UUID channelId, Optional<Long> afterSequence, Optional<Integer> limit);

    @PlatformQuery("Get governance corpus statistics — namespace, template, and pattern counts")
    GovernanceCorpusStats governanceCorpusStats();


    @PlatformMutation("Set governance extraction layers for a channel. Layers: MCP_STRUCTURED. Comma-separated.")
    java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> setGovernanceLayers(java.util.UUID channelId, String layers);

    @PlatformQuery("Get governance extraction layers configured for a channel")
    java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> getGovernanceLayers(java.util.UUID channelId);
}

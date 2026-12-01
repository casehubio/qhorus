package io.casehub.qhorus.api.spi.audit;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.audit.AttestationSummary;
import io.casehub.qhorus.api.audit.CausalChainEntry;
import io.casehub.qhorus.api.audit.CausalGraph;
import io.casehub.qhorus.api.audit.LedgerEntryView;
import io.casehub.qhorus.api.audit.ObligationChainSummary;
import io.casehub.qhorus.api.audit.ObligationStats;
import io.casehub.qhorus.api.audit.PeerReviewResult;
import io.casehub.qhorus.api.audit.StalledObligation;
import io.casehub.qhorus.api.audit.TelemetrySummary;
import io.casehub.qhorus.api.audit.TimelineEntry;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@McpDomain(value = "qhorus/audit", app = "qhorus", summary = "Channel audit trail — actions, decisions, provenance")
public interface AuditApi {

    @GeneratePlugin(name = "qhorus.ledger-entries",
                    description = "Query the immutable audit ledger for a channel",
                    subject = "channelId")
    @PlatformQuery("Query the immutable audit ledger for a channel. sort: ASC or DESC")
    List<LedgerEntryView> ledgerEntries(UUID channelId, Optional<String> typeFilter,
            Optional<String> sender, Optional<String> since, Optional<Long> afterId,
            Optional<String> correlationId, Optional<String> sort, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.obligation-chain",
                    description = "Return computed enrichment for an obligation by correlation ID",
                    subject = "correlationId")
    @PlatformQuery("Return computed enrichment for an obligation by correlation ID")
    ObligationChainSummary obligationChain(UUID channelId, String correlationId);

    @GeneratePlugin(name = "qhorus.causal-chain",
                    description = "Walk causedByEntryId links from a ledger entry to root",
                    subject = "ledgerEntryId")
    @PlatformQuery("Walk causedByEntryId links from a ledger entry to root")
    List<CausalChainEntry> causalChain(UUID channelId, UUID ledgerEntryId);

    @GeneratePlugin(name = "qhorus.causal-graph",
                    description = "Build a cross-channel causal graph for a correlation ID",
                    subject = "correlationId")
    @PlatformQuery("Build a cross-channel causal graph for a correlation ID")
    CausalGraph causalGraph(String correlationId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.rendered-causal-graph", exclude = true)
    @PlatformQuery("Render a causal graph as readable indented text")
    String renderedCausalGraph(String correlationId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.stalled-obligations",
                    description = "List COMMAND entries with no terminal resolution older than threshold",
                    subject = "channelId")
    @PlatformQuery("List COMMAND entries with no terminal resolution older than threshold")
    List<StalledObligation> stalledObligations(UUID channelId,
            Optional<Integer> olderThanSeconds);

    @GeneratePlugin(name = "qhorus.obligation-stats",
                    description = "Return obligation outcome statistics for a channel",
                    subject = "channelId")
    @PlatformQuery("Return obligation outcome statistics for a channel")
    ObligationStats obligationStats(UUID channelId);

    @GeneratePlugin(name = "qhorus.telemetry-summary", exclude = true)
    @PlatformQuery("Aggregate EVENT telemetry grouped by tool name")
    TelemetrySummary telemetrySummary(UUID channelId, Optional<String> since);

    @GeneratePlugin(name = "qhorus.channel-timeline",
                    description = "Return messages and EVENTs interleaved chronologically",
                    subject = "channelId")
    @PlatformQuery("Return messages and EVENTs interleaved chronologically")
    List<TimelineEntry> channelTimeline(UUID channelId, Optional<Long> afterId,
            Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.obligation-activity",
                    description = "Return all ledger entries across channels for a correlation ID",
                    subject = "correlationId")
    @PlatformQuery("Return all ledger entries across channels for a correlation ID")
    List<LedgerEntryView> obligationActivity(String correlationId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.attestations",
                    description = "List all attestations on a ledger entry",
                    subject = "entryId")
    @PlatformQuery("List all attestations on a ledger entry")
    List<AttestationSummary> attestations(UUID entryId);

    @GeneratePlugin(name = "qhorus.attest",
                    description = "Record a peer attestation — verdict: ENDORSED or CHALLENGED",
                    subject = "entryId")
    @PlatformMutation("Record a peer attestation — verdict: ENDORSED or CHALLENGED")
    AttestationSummary attest(UUID entryId, String verdict, String evidence);

    @GeneratePlugin(name = "qhorus.request-peer-review",
                    description = "Send peer review QUERYs to reviewers for a ledger entry",
                    subject = "entryId")
    @PlatformMutation("Send peer review QUERYs to reviewers for a ledger entry")
    PeerReviewResult requestPeerReview(UUID entryId, List<String> reviewerIds,
            UUID channelId);
}

package io.casehub.qhorus.api.spi.compliance;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.compliance.ComplianceReportRecordView;
import io.casehub.qhorus.api.compliance.ComplianceScheduleInput;
import io.casehub.qhorus.api.compliance.ComplianceScheduleUpdateInput;
import io.casehub.qhorus.api.compliance.ComplianceScheduleView;
import io.casehub.qhorus.api.compliance.report.AttributionReport;
import io.casehub.qhorus.api.compliance.report.JudgmentAttributionReport;
import io.casehub.qhorus.api.compliance.report.JudgmentFulfillmentReport;
import io.casehub.qhorus.api.compliance.report.ObligationReport;
import io.casehub.qhorus.api.compliance.report.PropertyVerificationReport;
import io.casehub.qhorus.api.compliance.report.ProvenanceReport;
import io.casehub.qhorus.api.compliance.report.TrustHistoryReport;
import io.casehub.qhorus.api.compliance.report.ViolationReport;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@McpDomain(value = "qhorus/compliance", app = "qhorus", summary = "Channel compliance — obligations, violations, audit, trust")
public interface ComplianceApi {

    @GeneratePlugin(name = "qhorus.compliance-attribution",
                    description = "Get compliance attribution report",
                    subject = "correlationId")
    @PlatformQuery("Get compliance attribution report")
    AttributionReport complianceAttribution(String correlationId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.compliance-obligations",
                    description = "Get compliance obligations report",
                    subject = "channelId")
    @PlatformQuery("Get compliance obligations report. from/to: ISO-8601 instant")
    ObligationReport complianceObligations(String channelId, Optional<String> from, Optional<String> to);

    @GeneratePlugin(name = "qhorus.compliance-violations",
                    description = "Get compliance violations report",
                    subject = "channelId")
    @PlatformQuery("Get compliance violations report. from/to: ISO-8601 instant")
    ViolationReport complianceViolations(String channelId, Optional<String> from, Optional<String> to);

    @GeneratePlugin(name = "qhorus.compliance-trust-history",
                    description = "Get compliance trust history report",
                    subject = "actorId")
    @PlatformQuery("Get compliance trust history report. from/to: ISO-8601 instant")
    TrustHistoryReport complianceTrustHistory(String actorId, Optional<String> from, Optional<String> to);

    @GeneratePlugin(name = "qhorus.compliance-provenance",
                    description = "Get compliance provenance report",
                    subject = "correlationId")
    @PlatformQuery("Get compliance provenance report")
    ProvenanceReport complianceProvenance(String correlationId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.compliance-reports",
                    description = "List compliance reports")
    @PlatformQuery("List compliance reports")
    List<ComplianceReportRecordView> complianceReports(Optional<String> reportType, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.compliance-judgment-attribution",
                    description = "Get judgment attribution report",
                    subject = "judgmentId")
    @PlatformQuery("Get judgment attribution report")
    JudgmentAttributionReport complianceJudgmentAttribution(String judgmentId, Optional<Integer> limit);

    @GeneratePlugin(name = "qhorus.compliance-judgment-fulfillment",
                    description = "Get judgment fulfillment report")
    @PlatformQuery("Get judgment fulfillment report. from/to: ISO-8601 instant")
    JudgmentFulfillmentReport complianceJudgmentFulfillment(Optional<String> from, Optional<String> to, Optional<String> judgmentType, Optional<String> actorId);

    @GeneratePlugin(name = "qhorus.compliance-property-verification",
                    description = "Get property verification report")
    @PlatformQuery("Get property verification report. from/to: ISO-8601 instant")
    PropertyVerificationReport compliancePropertyVerification(Optional<String> from, Optional<String> to);

    @GeneratePlugin(name = "qhorus.create-compliance-schedule",
                    description = "Create a compliance report schedule")
    @PlatformMutation("Create a compliance report schedule")
    ComplianceScheduleView createComplianceSchedule(ComplianceScheduleInput input);

    @GeneratePlugin(name = "qhorus.update-compliance-schedule",
                    description = "Update a compliance report schedule")
    @PlatformMutation("Update a compliance report schedule")
    ComplianceScheduleView updateComplianceSchedule(ComplianceScheduleUpdateInput input);

    @GeneratePlugin(name = "qhorus.delete-compliance-schedule",
                    description = "Delete a compliance report schedule",
                    subject = "id")
    @PlatformMutation("Delete a compliance report schedule")
    boolean deleteComplianceSchedule(UUID id);

    @GeneratePlugin(name = "qhorus.delete-compliance-report",
                    description = "Delete a compliance report",
                    subject = "id")
    @PlatformMutation("Delete a compliance report")
    boolean deleteComplianceReport(UUID id);
}

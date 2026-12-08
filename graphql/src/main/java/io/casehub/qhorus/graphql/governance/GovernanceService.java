package io.casehub.qhorus.graphql.governance;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.casehub.qhorus.api.governance.GovernanceActCatalogue;
import io.casehub.qhorus.api.governance.GovernanceActMatch;
import io.casehub.qhorus.api.governance.GovernanceCorpusStats;
import io.casehub.qhorus.api.governance.GovernanceLedgerMatch;
import io.casehub.qhorus.api.governance.GovernanceMatchReader;
import io.casehub.qhorus.api.governance.GovernanceMatchResult;
import io.casehub.qhorus.api.governance.GovernanceNamespaceInfo;
import io.casehub.qhorus.api.message.Commitment;
import io.casehub.qhorus.api.message.CommitmentPage;
import io.casehub.qhorus.api.message.CommitmentQuery;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.qhorus.api.spi.governance.GovernanceApi;
import io.casehub.qhorus.api.store.CommitmentReader;
import io.casehub.qhorus.api.store.WatchdogStore;
import io.casehub.qhorus.api.store.query.WatchdogQuery;
import io.casehub.qhorus.api.watchdog.Watchdog;
import io.casehub.qhorus.api.watchdog.WatchdogAction;
import io.casehub.qhorus.api.watchdog.WatchdogConditionType;
import io.casehub.qhorus.runtime.governance.GovernanceActMatchingService;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class GovernanceService implements GovernanceApi {

    private final CommitmentReader             commitmentReader;
    private final WatchdogStore                watchdogStore;
    private final GovernanceActMatchingService matchingService;
    private final GovernanceActCatalogue       catalogue;
    private final InMemoryTemplateRegistry      templateRegistry;
    private final GovernanceMatchReader        matchReader;
    private final CurrentPrincipal             currentPrincipal;
    private final io.casehub.qhorus.api.channel.ChannelManager channelManager;
    private final io.casehub.qhorus.api.store.ChannelStore     channelStore;


    public GovernanceService(CommitmentReader commitmentReader, WatchdogStore watchdogStore,
                             GovernanceActMatchingService matchingService,
                             GovernanceActCatalogue catalogue,
                             InMemoryTemplateRegistry templateRegistry,
                             GovernanceMatchReader matchReader,
                             CurrentPrincipal currentPrincipal,
                             io.casehub.qhorus.api.channel.ChannelManager channelManager,
                             io.casehub.qhorus.api.store.ChannelStore channelStore) {
        this.commitmentReader = commitmentReader;
        this.watchdogStore    = watchdogStore;
        this.matchingService  = matchingService;
        this.catalogue        = catalogue;
        this.templateRegistry = templateRegistry;
        this.matchReader      = matchReader;
        this.currentPrincipal = currentPrincipal;
        this.channelManager   = channelManager;
        this.channelStore     = channelStore;
    }

    @Override
    public CommitmentPage commitments(CommitmentQuery query) {
        int offset = query != null && query.offset() != null ? query.offset() : 0;
        int limit  = query != null && query.limit() != null ? query.limit() : 20;

        List<Commitment> all   = resolveCommitments(query);
        int              total = all.size();
        int              end   = Math.min(offset + limit, total);
        List<Commitment> items = offset < total
                                 ? all.subList(offset, end)
                                 : List.of();

        boolean hasNext = end < total;
        return new CommitmentPage(items, hasNext, null);
    }


    @Override
    public List<Commitment> pendingCommitments() {
        return commitmentReader.findAllOpen();
    }

    @Override
    public List<Commitment> myCommitments(UUID channelId, String sender, String role) {
        String r = role == null ? "both" : role.toLowerCase();
        return switch (r) {
            case "obligor" -> commitmentReader.findOpenByObligor(sender, channelId);
            case "requester" -> commitmentReader.findOpenByRequester(sender, channelId);
            default -> {
                var list = new ArrayList<>(commitmentReader.findOpenByObligor(sender, channelId));
                list.addAll(commitmentReader.findOpenByRequester(sender, channelId));
                list.sort(Comparator.comparing(Commitment::createdAt));
                yield list;
            }
        };
    }

    @Override
    public Commitment commitment(String correlationId) {
        return commitmentReader.findByCorrelationId(correlationId)
                               .orElseThrow(() -> new IllegalArgumentException(
                                       "No commitment found for correlation_id=" + correlationId));
    }

    @Override
    public List<Watchdog> watchdogs() {
        return watchdogStore.scan(WatchdogQuery.all());
    }

    @Override
    public Watchdog registerWatchdog(String conditionType, Optional<String> targetNameInput, Optional<Integer> thresholdSecondsInput, Optional<Integer> thresholdCountInput, Optional<Integer> similarityPctInput, Optional<String> notificationChannelInput, String createdBy, Optional<String> actionInput) {
        String  targetName          = targetNameInput.orElse(null);
        Integer thresholdSeconds    = thresholdSecondsInput.orElse(null);
        Integer thresholdCount      = thresholdCountInput.orElse(null);
        Integer similarityPct       = similarityPctInput.orElse(null);
        String  notificationChannel = notificationChannelInput.orElse(null);
        String  action              = actionInput.orElse(null);
        WatchdogConditionType type = WatchdogConditionType.fromString(conditionType)
                                                          .orElseThrow(() -> new IllegalArgumentException(
                                                                  "Unknown condition_type: " + conditionType));
        WatchdogAction parsedAction = WatchdogAction.ALERT;
        if (action != null && !action.isBlank()) {
            parsedAction = WatchdogAction.valueOf(action);
        }
        return watchdogStore.put(Watchdog.builder(type, targetName)
                                         .thresholdSeconds(thresholdSeconds).thresholdCount(thresholdCount)
                                         .similarityPct(similarityPct)
                                         .notificationChannel(notificationChannel).createdBy(createdBy)
                                         .action(parsedAction).build());
    }

    @Override
    public boolean deleteWatchdog(UUID watchdogId) {
        boolean found = watchdogStore.find(watchdogId).isPresent();
        if (found) {
            watchdogStore.delete(watchdogId);
        }
        return found;
    }

    @Override
    public List<GovernanceNamespaceInfo> governanceNamespaces() {
        return templateRegistry.namespaces().stream()
                               .map(ns -> new GovernanceNamespaceInfo(ns, templateRegistry.schemas(ns).size()))
                               .sorted(Comparator.comparing(GovernanceNamespaceInfo::namespace))
                               .toList();
    }

    @Override
    public GovernanceMatchResult matchGovernanceAct(String content, Optional<String> messageType) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content is required");
        }
        MessageType        type   = messageType.map(mt -> MessageType.valueOf(mt.toUpperCase())).orElse(null);
        GovernanceActMatch result = matchingService.match(content, type);
        return switch (result) {
            case GovernanceActMatch.Matched m -> GovernanceMatchResult.matched(m.namespace(), m.templateName(), m.fields(), m.confidence().score(), m.confidence().band().name());
            case GovernanceActMatch.NearMiss n -> GovernanceMatchResult.nearMiss(n.namespace(), n.suggestedTemplate(), n.suggestedFormat());
            case GovernanceActMatch.Unmatched u -> GovernanceMatchResult.unmatched();
        };
    }

    @Override
    public List<GovernanceLedgerMatch> governanceMatches(UUID channelId, Optional<Long> afterSequence, Optional<Integer> limit) {
        int maxResults = limit.orElse(50);
        return matchReader.findGovernanceMatches(
                channelId, afterSequence.orElse(null), maxResults, currentPrincipal.tenancyId());
    }

    @Override
    public GovernanceCorpusStats governanceCorpusStats() {
        List<GovernanceNamespaceInfo> namespaces     = governanceNamespaces();
        int                           totalTemplates = namespaces.stream().mapToInt(GovernanceNamespaceInfo::templateCount).sum();
        int totalPatterns = templateRegistry.namespaces().stream()
                                            .flatMap(ns -> templateRegistry.schemas(ns).stream())
                                            .mapToInt(s -> s.patterns().size())
                                            .sum();
        return new GovernanceCorpusStats(namespaces.size(), totalTemplates, totalPatterns, namespaces);
    }

    private List<Commitment> resolveCommitments(CommitmentQuery query) {
        if (query == null) {
            return commitmentReader.findAllOpen();
        }
        if (query.channelId() != null && query.state() != null) {
            return commitmentReader.findByState(query.state(), query.channelId());
        }
        if (query.channelId() != null && query.obligor() != null) {
            return commitmentReader.findOpenByObligor(query.obligor(), query.channelId());
        }
        if (query.channelId() != null && query.requester() != null) {
            return commitmentReader.findOpenByRequester(query.requester(), query.channelId());
        }
        if (query.channelId() != null) {
            return commitmentReader.findByChannel(query.channelId());
        }
        if (query.obligor() != null) {
            return commitmentReader.findOpenByObligor(query.obligor());
        }
        return commitmentReader.findAllOpen();
    }

    @Override
    public java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> setGovernanceLayers(UUID channelId, String layers) {
        java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> parsed =
                io.casehub.qhorus.api.governance.GovernanceExtractionLayer.fromCsv(layers);
        String                        csv       = io.casehub.qhorus.api.governance.GovernanceExtractionLayer.toCsv(parsed);
        java.util.Map<String, String> overrides = new java.util.HashMap<>();
        overrides.put("governance-layers", csv.isEmpty() ? null : csv);
        channelManager.setPolicyOverrides(channelId, overrides);
        return parsed;
    }

    @Override
    public java.util.Set<io.casehub.qhorus.api.governance.GovernanceExtractionLayer> getGovernanceLayers(UUID channelId) {
        return channelStore.find(channelId)
                           .map(io.casehub.qhorus.runtime.governance.GovernanceLayerResolver::resolve)
                           .orElse(java.util.Set.of());
    }
}

package io.casehub.qhorus.runtime.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.qhorus.api.governance.CandidateValidation;
import io.casehub.qhorus.api.governance.CorpusCandidate;
import io.casehub.template.registry.CollisionDetector;
import io.casehub.template.registry.CorpusQualityHarness;
import io.casehub.template.registry.CorpusQualityReport;
import io.casehub.template.registry.InMemoryTemplateRegistry;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateNamespace;
import io.casehub.template.registry.TemplateSchema;
import io.casehub.template.registry.UnifiedTemplateRegistry;
import io.casehub.template.registry.VariationFixture;
import io.casehub.yaml.core.resolver.VariableConstraint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class CorpusCandidateValidator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final double qualityThreshold;

    public CorpusCandidateValidator(double qualityThreshold) {
        this.qualityThreshold = qualityThreshold;
    }

    public CandidateValidation validate(CorpusCandidate candidate, UnifiedTemplateRegistry registry) {
        if (!PatternDiscriminator.hasLiteralAnchor(candidate.pattern())) {
            return new CandidateValidation(candidate.id(), candidate.pattern(), false,
                    "Pattern has no literal anchor — after removing ${variable} references, " +
                    "at least one alphabetic word of 2+ characters is required.");
        }

        Map<String, VariableConstraint> parsedVars = parseVariables(candidate.variables());

        List<CollisionDetector.Collision> collisions = CollisionDetector.detect(
                List.of(candidate.pattern()), parsedVars,
                candidate.namespace(), candidate.templateName(), registry);
        if (!collisions.isEmpty()) {
            CollisionDetector.Collision c = collisions.get(0);
            return new CandidateValidation(candidate.id(), candidate.pattern(), false,
                    "Pattern collision with " + c.collidingNamespace() + ":" + c.collidingTemplate());
        }

        InMemoryTemplateRegistry tempRegistry = buildTempRegistry(candidate, registry);
        String testInput = substituteTestValues(candidate.pattern(), parsedVars);
        VariationFixture fixture = new VariationFixture(candidate.templateName(), testInput, true, Map.of());
        CorpusQualityHarness harness = new CorpusQualityHarness(tempRegistry);
        CorpusQualityReport report = harness.evaluate(candidate.namespace(), List.of(fixture));

        if (report.matchRate() < qualityThreshold) {
            return new CandidateValidation(candidate.id(), candidate.pattern(), false,
                    "Quality check failed: match rate " + String.format("%.1f%%", report.matchRate() * 100)
                    + " below threshold " + String.format("%.1f%%", qualityThreshold * 100));
        }

        return new CandidateValidation(candidate.id(), candidate.pattern(), true, null);
    }

    public List<CandidateValidation> validateBatch(List<CorpusCandidate> candidates,
                                                     UnifiedTemplateRegistry registry) {
        List<CandidateValidation> results = new ArrayList<>();
        for (CorpusCandidate candidate : candidates) {
            results.add(validate(candidate, registry));
        }
        return results;
    }

    InMemoryTemplateRegistry buildTempRegistry(CorpusCandidate candidate,
                                                UnifiedTemplateRegistry registry) {
        InMemoryTemplateRegistry temp = new InMemoryTemplateRegistry();
        for (String ns : registry.namespaces()) {
            List<TemplateSchema> schemas = registry.schemas(ns);
            Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
            for (TemplateSchema schema : schemas) {
                List<String> patterns = new ArrayList<>(schema.patterns());
                if (ns.equals(candidate.namespace()) && schema.templateName().equals(candidate.templateName())) {
                    patterns.add(candidate.pattern());
                }
                defs.put(schema.templateName(), new TemplateDefinition(schema.templateName(), patterns,
                        schema.variables(), null));
            }
            if (ns.equals(candidate.namespace()) && !defs.containsKey(candidate.templateName())) {
                Map<String, VariableConstraint> vars = parseVariables(candidate.variables());
                defs.put(candidate.templateName(), new TemplateDefinition(
                        candidate.templateName(), List.of(candidate.pattern()), vars, null));
            }
            if (!defs.isEmpty()) {
                temp.register(new TemplateNamespace(ns, defs, "en"));
            }
        }
        if (!registry.namespaces().contains(candidate.namespace())) {
            Map<String, VariableConstraint> vars = parseVariables(candidate.variables());
            Map<String, TemplateDefinition> defs = new LinkedHashMap<>();
            defs.put(candidate.templateName(), new TemplateDefinition(
                    candidate.templateName(), List.of(candidate.pattern()), vars, null));
            temp.register(new TemplateNamespace(candidate.namespace(), defs, "en"));
        }
        return temp;
    }

    static Map<String, VariableConstraint> parseVariables(String variablesJson) {
        if (variablesJson == null || variablesJson.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode root = MAPPER.readTree(variablesJson);
            Map<String, VariableConstraint> result = new LinkedHashMap<>();
            var fields = root.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String type = "string";
                JsonNode typeNode = entry.getValue().get("type");
                if (typeNode != null) type = typeNode.asText();
                VariableConstraint constraint;
                if ("enum".equals(type)) {
                    JsonNode valuesNode = entry.getValue().get("values");
                    List<String> values = new ArrayList<>();
                    if (valuesNode != null && valuesNode.isArray()) {
                        for (JsonNode v : valuesNode) values.add(v.asText());
                    }
                    constraint = VariableConstraint.enumOf(values.toArray(new String[0]));
                } else {
                    constraint = VariableConstraint.string();
                }
                result.put(entry.getKey(), constraint);
            }
            return result;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String substituteTestValues(String pattern, Map<String, VariableConstraint> variables) {
        String result = pattern;
        for (var entry : variables.entrySet()) {
            String placeholder = "${" + entry.getKey() + "}";
            if (!result.contains(placeholder)) continue;
            result = result.replace(placeholder, "__test_" + entry.getKey() + "__");
        }
        return result;
    }
}

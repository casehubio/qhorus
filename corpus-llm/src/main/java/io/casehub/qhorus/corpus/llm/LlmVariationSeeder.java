package io.casehub.qhorus.corpus.llm;

import dev.langchain4j.model.chat.ChatModel;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.VariationSeeder;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@ApplicationScoped
public class LlmVariationSeeder implements VariationSeeder {

    private static final Pattern NUMBERED_LINE = Pattern.compile("^\\d+[.)\\s]+(.+)$", Pattern.MULTILINE);

    @Inject
    ChatModel model;

    LlmVariationSeeder() {}

    public LlmVariationSeeder(ChatModel model) {
        this.model = model;
    }

    @Override
    public List<String> seed(TemplateDefinition template, String language) {
        String prompt = buildPrompt(template, language, 10);
        String response = model.chat(prompt);
        return parseVariations(response);
    }

    String buildPrompt(TemplateDefinition template, String language, int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("Generate ").append(count).append(" natural language variations of the following template.\n\n");
        sb.append("Template name: ").append(template.name()).append("\n");
        sb.append("Language: ").append(language).append("\n\n");
        sb.append("Existing patterns:\n");
        for (String pattern : template.patterns()) {
            sb.append("- ").append(pattern).append("\n");
        }
        sb.append("\nVariable slots (MUST preserve exactly as written):\n");
        for (var entry : template.variables().entrySet()) {
            sb.append("- ${").append(entry.getKey()).append("}\n");
        }
        sb.append("\nRules:\n");
        sb.append("- Each variation must contain ALL ${variable} placeholders from the existing patterns\n");
        sb.append("- Vary sentence structure, phrasing, and tone\n");
        sb.append("- Maintain the same semantic meaning\n");
        sb.append("- Each variation must include at least one literal word (not a variable)\n");
        sb.append("- Output as a numbered list, one variation per line\n");
        return sb.toString();
    }

    static List<String> parseVariations(String response) {
        List<String> variations = new ArrayList<>();
        Matcher matcher = NUMBERED_LINE.matcher(response);
        while (matcher.find()) {
            String line = matcher.group(1).trim();
            if (!line.isBlank()) {
                variations.add(line);
            }
        }
        if (variations.isEmpty()) {
            for (String line : response.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.isBlank() && trimmed.contains("${")) {
                    variations.add(trimmed);
                }
            }
        }
        return variations;
    }
}

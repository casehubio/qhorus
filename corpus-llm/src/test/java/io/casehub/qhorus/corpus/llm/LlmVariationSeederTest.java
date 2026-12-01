package io.casehub.qhorus.corpus.llm;

import dev.langchain4j.model.chat.ChatModel;
import io.casehub.template.registry.TemplateDefinition;
import io.casehub.yaml.core.resolver.VariableConstraint;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LlmVariationSeederTest {

    @Test
    void seed_parsesNumberedLines() {
        ChatModel model = mock(ChatModel.class);
        when(model.chat(anyString())).thenReturn(
                "1. ${assignee}, please take care of ${task}\n" +
                "2. ${task} is now yours, ${assignee}\n" +
                "3. ${assignee} — handle ${task} right away\n");
        LlmVariationSeeder seeder = new LlmVariationSeeder(model);
        TemplateDefinition def = new TemplateDefinition("assignment",
                List.of("${assignee}, please handle ${task}"),
                Map.of("assignee", VariableConstraint.string(),
                       "task", VariableConstraint.string()), null);

        List<String> result = seeder.seed(def, "en");

        assertThat(result).hasSize(3);
        assertThat(result).allMatch(v -> v.contains("${assignee}") && v.contains("${task}"));
    }

    @Test
    void buildPrompt_includesAllVariables() {
        LlmVariationSeeder seeder = new LlmVariationSeeder(null);
        TemplateDefinition def = new TemplateDefinition("assignment",
                List.of("${assignee}, please handle ${task}"),
                Map.of("assignee", VariableConstraint.string(),
                       "task", VariableConstraint.string()), null);

        String prompt = seeder.buildPrompt(def, "en", 10);

        assertThat(prompt).contains("${assignee}");
        assertThat(prompt).contains("${task}");
        assertThat(prompt).contains("Generate 10");
    }

    @Test
    void parseVariations_handlesFallbackFormat() {
        List<String> result = LlmVariationSeeder.parseVariations(
                "Here are the variations:\n" +
                "${assignee}, urgently handle ${task}\n" +
                "${task} needs ${assignee}'s attention\n");

        assertThat(result).hasSize(2);
    }
}

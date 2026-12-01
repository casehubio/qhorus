package io.casehub.qhorus.api.governance;

public record TemplateSuggestion(
    String outcome,
    String namespace,
    String templateName,
    String suggestedFormat,
    double score
) {
    public static TemplateSuggestion matched(String namespace, String templateName, double score) {
        return new TemplateSuggestion("matched", namespace, templateName, null, score);
    }

    public static TemplateSuggestion nearMiss(String namespace, String templateName, String format) {
        return new TemplateSuggestion("near_miss", namespace, templateName, format, 0.0);
    }

    public static TemplateSuggestion newTemplate(String namespace, String templateName) {
        return new TemplateSuggestion("new_template", namespace, templateName, null, 0.0);
    }
}

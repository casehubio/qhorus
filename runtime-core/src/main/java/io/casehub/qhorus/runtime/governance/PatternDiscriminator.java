package io.casehub.qhorus.runtime.governance;

import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateNamespace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Filters template patterns that lack literal word anchors.
 * A pattern like "${decision}" matches any input and provides
 * zero discriminating power — it is not a "complete match."
 */
public final class PatternDiscriminator {

    private static final Pattern VARIABLE_REF = Pattern.compile("\\$\\{[^}]+}");
    private static final Pattern LITERAL_WORD = Pattern.compile("[a-zA-Z']{2,}");

    private PatternDiscriminator() {}

    public static boolean hasLiteralAnchor(String pattern) {
        String stripped = VARIABLE_REF.matcher(pattern).replaceAll("");
        return LITERAL_WORD.matcher(stripped).find();
    }

    public static List<String> findWeakPatterns(TemplateNamespace ns) {
        List<String> weak = new ArrayList<>();
        for (TemplateDefinition def : ns.templates().values()) {
            for (String pattern : def.patterns()) {
                if (!hasLiteralAnchor(pattern)) {
                    weak.add(ns.name() + ":" + def.name() + " → " + pattern);
                }
            }
        }
        return weak;
    }

    public static TemplateNamespace filterWeakPatterns(TemplateNamespace ns) {
        Map<String, TemplateDefinition> filtered = new LinkedHashMap<>();
        for (var entry : ns.templates().entrySet()) {
            TemplateDefinition def = entry.getValue();
            List<String> strongPatterns = new ArrayList<>();
            for (String pattern : def.patterns()) {
                if (hasLiteralAnchor(pattern)) {
                    strongPatterns.add(pattern);
                }
            }
            if (!strongPatterns.isEmpty()) {
                filtered.put(entry.getKey(),
                        new TemplateDefinition(def.name(), strongPatterns,
                                def.variables(), def.messageFormat()));
            }
        }
        if (filtered.isEmpty()) {
            return null;
        }
        return new TemplateNamespace(ns.name(), filtered, ns.language(), ns.version());
    }
}

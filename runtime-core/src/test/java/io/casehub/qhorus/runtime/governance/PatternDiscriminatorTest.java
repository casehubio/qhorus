package io.casehub.qhorus.runtime.governance;

import io.casehub.template.registry.TemplateDefinition;
import io.casehub.template.registry.TemplateNamespace;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PatternDiscriminatorTest {

    @Test
    void pureVariable_noAnchor() {
        assertFalse(PatternDiscriminator.hasLiteralAnchor("${decision}"));
    }

    @Test
    void twoVariables_emDashSeparator_noAnchor() {
        assertFalse(PatternDiscriminator.hasLiteralAnchor("${decision} — ${rationale}"));
    }

    @Test
    void singleCharLiteral_noAnchor() {
        assertFalse(PatternDiscriminator.hasLiteralAnchor("I ${decision} ${subject}"));
    }

    @Test
    void literalWord_hasAnchor() {
        assertTrue(PatternDiscriminator.hasLiteralAnchor("I vote to ${decision} ${subject}"));
    }

    @Test
    void pureLiteral_hasAnchor() {
        assertTrue(PatternDiscriminator.hasLiteralAnchor("approved"));
    }

    @Test
    void contractionCounts_hasAnchor() {
        assertTrue(PatternDiscriminator.hasLiteralAnchor("I'll handle ${action}"));
    }

    @Test
    void multipleAnchors_hasAnchor() {
        assertTrue(PatternDiscriminator.hasLiteralAnchor("assigning ${task} to ${assignee}"));
    }

    @Test
    void findWeakPatterns_detectsAll() {
        var templates = new LinkedHashMap<String, TemplateDefinition>();
        templates.put("test", new TemplateDefinition("test",
                List.of("${x}", "good ${y}", "${a} — ${b}"), Map.of()));

        var ns = new TemplateNamespace("ns:test", templates);
        List<String> weak = PatternDiscriminator.findWeakPatterns(ns);
        assertEquals(2, weak.size());
    }

    @Test
    void filterWeakPatterns_removesWeak_keepsStrong() {
        var templates = new LinkedHashMap<String, TemplateDefinition>();
        templates.put("test", new TemplateDefinition("test",
                List.of("${x}", "good ${y}", "${a} — ${b}"), Map.of()));

        var ns = new TemplateNamespace("ns:test", templates);
        TemplateNamespace filtered = PatternDiscriminator.filterWeakPatterns(ns);

        assertNotNull(filtered);
        assertEquals(1, filtered.templates().get("test").patterns().size());
        assertEquals("good ${y}", filtered.templates().get("test").patterns().getFirst());
    }

    @Test
    void filterWeakPatterns_allWeak_returnsNull() {
        var templates = new LinkedHashMap<String, TemplateDefinition>();
        templates.put("test", new TemplateDefinition("test",
                List.of("${x}", "${a} — ${b}"), Map.of()));

        var ns = new TemplateNamespace("ns:test", templates);
        assertNull(PatternDiscriminator.filterWeakPatterns(ns));
    }

    @Test
    void filterWeakPatterns_allStrong_returnsUnchanged() {
        var templates = new LinkedHashMap<String, TemplateDefinition>();
        templates.put("test", new TemplateDefinition("test",
                List.of("assigning ${task} to ${assignee}", "approved"), Map.of()));

        var ns = new TemplateNamespace("ns:test", templates);
        TemplateNamespace filtered = PatternDiscriminator.filterWeakPatterns(ns);

        assertNotNull(filtered);
        assertEquals(2, filtered.templates().get("test").patterns().size());
    }

    @Test
    void filterWeakPatterns_removesEmptyTemplates() {
        var templates = new LinkedHashMap<String, TemplateDefinition>();
        templates.put("strong", new TemplateDefinition("strong",
                List.of("assigning ${task} to ${assignee}"), Map.of()));
        templates.put("weak", new TemplateDefinition("weak",
                List.of("${x}"), Map.of()));

        var ns = new TemplateNamespace("ns:test", templates);
        TemplateNamespace filtered = PatternDiscriminator.filterWeakPatterns(ns);

        assertNotNull(filtered);
        assertEquals(1, filtered.templates().size());
        assertTrue(filtered.templates().containsKey("strong"));
        assertFalse(filtered.templates().containsKey("weak"));
    }
}

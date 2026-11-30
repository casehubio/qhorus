package io.casehub.qhorus.runtime.governance;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.api.governance.GovernanceActTemplate;
import io.casehub.qhorus.api.governance.GovernanceActTemplate.Field;
import io.casehub.qhorus.api.governance.GovernanceActTemplate.FieldType;
import io.casehub.qhorus.api.message.MessageType;

class DefaultGovernanceActCatalogueTest {

    private DefaultGovernanceActCatalogue catalogue;

    @BeforeEach
    void setUp() {
        catalogue = new DefaultGovernanceActCatalogue(BuiltInGovernanceActs.ALL);
    }

    @Test
    void findByQualifiedName_returnsBuiltIn() {
        var result = catalogue.findByQualifiedName("governance:review:vote");
        assertTrue(result.isPresent());
        assertEquals("vote", result.get().name());
    }

    @Test
    void findByQualifiedName_returnsEmptyForUnknown() {
        assertTrue(catalogue.findByQualifiedName("unknown:template").isEmpty());
    }

    @Test
    void findByNamespace_returnsAllInNamespace() {
        var results = catalogue.findByNamespace("governance:review");
        assertEquals(4, results.size());
        assertTrue(results.stream().allMatch(t -> t.namespace().equals("governance:review")));
    }

    @Test
    void findByNamespace_returnsEmptyForUnknown() {
        assertTrue(catalogue.findByNamespace("unknown").isEmpty());
    }

    @Test
    void findByApplicableType_returnsDoneTemplates() {
        var results = catalogue.findByApplicableType(MessageType.DONE);
        assertFalse(results.isEmpty());
        assertTrue(results.stream().allMatch(t -> t.applicableTypes().contains(MessageType.DONE)));
    }

    @Test
    void findByApplicableType_excludesImplicitTemplates() {
        var results = catalogue.findByApplicableType(MessageType.DONE);
        assertTrue(results.stream().noneMatch(t -> t.namespace().equals("governance:implicit")));
    }

    @Test
    void all_returnsAllTemplates() {
        assertEquals(11, catalogue.all().size());
    }

    @Test
    void all_returnsUnmodifiableList() {
        assertThrows(UnsupportedOperationException.class,
                () -> catalogue.all().add(BuiltInGovernanceActs.VOTE));
    }

    @Test
    void register_addsNewTemplate() {
        var custom = new GovernanceActTemplate("custom:ns", "test",
                List.of(new Field("f", FieldType.STRING, true)),
                List.of(MessageType.STATUS));
        catalogue.register(custom);

        assertTrue(catalogue.findByQualifiedName("custom:ns:test").isPresent());
        assertEquals(12, catalogue.all().size());
    }

    @Test
    void register_throwsOnDuplicate() {
        assertThrows(IllegalArgumentException.class,
                () -> catalogue.register(BuiltInGovernanceActs.VOTE));
    }

    @Test
    void deregister_removesCustomTemplate() {
        var custom = new GovernanceActTemplate("custom:ns", "test",
                List.of(new Field("f", FieldType.STRING, true)),
                List.of());
        catalogue.register(custom);
        assertTrue(catalogue.deregister("custom:ns:test"));
        assertTrue(catalogue.findByQualifiedName("custom:ns:test").isEmpty());
    }

    @Test
    void deregister_returnsFalseForUnknown() {
        assertFalse(catalogue.deregister("unknown:template"));
    }

    @Test
    void deregister_throwsForBuiltIn() {
        assertThrows(IllegalStateException.class,
                () -> catalogue.deregister("governance:review:vote"));
    }

    @Test
    void concurrentRegistration_isThreadSafe() throws Exception {
        int threadCount = 10;
        var latch = new CountDownLatch(1);
        try (ExecutorService exec = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                exec.submit(() -> {
                    try {
                        latch.await();
                        catalogue.register(new GovernanceActTemplate(
                                "concurrent:ns", "template_" + idx,
                                List.of(new Field("f", FieldType.STRING, true)),
                                List.of()));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            latch.countDown();
            exec.shutdown();
            assertTrue(exec.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals(11 + threadCount, catalogue.all().size());
    }
}

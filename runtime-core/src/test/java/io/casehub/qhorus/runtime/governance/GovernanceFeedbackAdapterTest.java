package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.AtomicIntent;
import io.casehub.platform.api.nlp.IntentFeedback;
import io.casehub.platform.api.nlp.IntentRegistry;
import io.casehub.platform.api.nlp.IntentResolution;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GovernanceFeedbackAdapterTest {

    @Test
    void confirmActCallsFeedbackWithResolvedIntent() {
        var registry = new StubIntentRegistry();
        registry.register(new AtomicIntent("approval", "governance:review", Set.of("approver")));

        var confirmed = new AtomicReference<IntentResolution.Resolved>();
        var confirmedText = new AtomicReference<String>();
        IntentFeedback feedback = (resolved, text) -> {
            confirmed.set(resolved);
            confirmedText.set(text);
        };

        var adapter = new GovernanceFeedbackAdapter(registry, feedback);
        adapter.confirmAct("approval", "governance:review", "I approve this review",
                Map.of("approver", "alice"));

        assertThat(confirmed.get()).isNotNull();
        assertThat(confirmed.get().intent().name()).isEqualTo("approval");
        assertThat(confirmedText.get()).isEqualTo("I approve this review");
    }

    @Test
    void confirmActRegistersUnknownIntent() {
        var registry = new StubIntentRegistry();
        IntentFeedback feedback = (resolved, text) -> {};

        var adapter = new GovernanceFeedbackAdapter(registry, feedback);
        adapter.confirmAct("new-act", "governance:custom", "some text", Map.of());

        assertThat(registry.resolve("new-act", "governance:custom")).isPresent();
    }

    @Test
    void unavailableAdapterIsNoOp() {
        var adapter = new GovernanceFeedbackAdapter(null, null);
        assertThat(adapter.isAvailable()).isFalse();
        adapter.confirmAct("approval", "governance:review", "text", Map.of());
    }

    private static class StubIntentRegistry implements IntentRegistry {
        private final ConcurrentHashMap<String, AtomicIntent> intents = new ConcurrentHashMap<>();

        @Override
        public void register(AtomicIntent intent) {
            intents.put(intent.namespace() + ":" + intent.name(), intent);
        }

        @Override
        public Optional<AtomicIntent> resolve(String name, String namespace) {
            return Optional.ofNullable(intents.get(namespace + ":" + name));
        }

        @Override
        public Set<AtomicIntent> allIntents(String namespace) {
            return Set.of();
        }
    }
}

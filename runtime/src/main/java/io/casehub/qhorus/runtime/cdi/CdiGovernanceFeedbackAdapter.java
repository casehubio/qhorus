package io.casehub.qhorus.runtime.cdi;

import io.casehub.platform.api.nlp.IntentFeedback;
import io.casehub.platform.api.nlp.IntentRegistry;
import io.casehub.qhorus.runtime.governance.GovernanceFeedbackAdapter;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiGovernanceFeedbackAdapter extends GovernanceFeedbackAdapter {

    @Inject
    public CdiGovernanceFeedbackAdapter(Instance<IntentRegistry> intentRegistryInstance,
                                         Instance<IntentFeedback> feedbackInstance) {
        super(intentRegistryInstance.isResolvable() ? intentRegistryInstance.get() : null,
              feedbackInstance.isResolvable() ? feedbackInstance.get() : null);
    }

    CdiGovernanceFeedbackAdapter() {
        super();
    }
}
